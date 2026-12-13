use std::collections::{HashMap, VecDeque};
use std::sync::atomic::{AtomicU64, Ordering};

use axum::body::Body;
use axum::extract::{Path as AxumPath, Query, State};
use axum::http::{HeaderMap, HeaderName, HeaderValue, StatusCode};
use axum::response::{IntoResponse, Response};
use futures_util::TryStreamExt;
use parking_lot::Mutex;
use reqwest::Client;
use serde::Deserialize;
use url::Url;

use crate::server::AppState;

#[derive(Clone)]
pub struct RouteKind {
    pub source_url: String,
    pub headers: HashMap<String, String>,
}

pub struct StreamRegistry {
    seq: AtomicU64,
    max: usize,
    routes: Mutex<VecDeque<(String, RouteKind)>>,
    pub http: Client,
}

impl StreamRegistry {
    pub fn new(max: usize) -> Self {
        let http = Client::builder()
            .connect_timeout(std::time::Duration::from_secs(12))
            .build()
            .expect("reqwest stream client");
        Self {
            seq: AtomicU64::new(1),
            max,
            routes: Mutex::new(VecDeque::with_capacity(max + 1)),
            http,
        }
    }

    pub fn register_direct(&self, base_url: &str, source_url: String, headers: HashMap<String, String>) -> (String, String) {
        let id = format!("rs-{}", self.seq.fetch_add(1, Ordering::Relaxed));
        let ext = guess_ext(&source_url);
        self.insert(id.clone(), RouteKind { source_url, headers });
        (id.clone(), format!("{}/stream/{}/media{}", base_url, id, ext))
    }

    fn insert(&self, id: String, kind: RouteKind) {
        let mut q = self.routes.lock();
        while q.len() >= self.max {
            q.pop_front();
        }
        q.push_back((id, kind));
    }

    pub fn get(&self, id: &str) -> Option<RouteKind> {
        let q = self.routes.lock();
        q.iter().find(|(k, _)| k == id).map(|(_, v)| v.clone())
    }

    pub fn release(&self, id: &str) -> bool {
        let mut q = self.routes.lock();
        if let Some(pos) = q.iter().position(|(k, _)| k == id) {
            q.remove(pos);
            true
        } else {
            false
        }
    }

    pub fn release_all(&self) {
        self.routes.lock().clear();
    }
}

fn guess_ext(raw_url: &str) -> &'static str {
    let path = Url::parse(raw_url).map(|u| u.path().to_lowercase()).unwrap_or_default();
    if path.ends_with(".m3u8") {
        ".m3u8"
    } else if path.ends_with(".mpd") {
        ".mpd"
    } else if path.ends_with(".flv") {
        ".flv"
    } else if path.ends_with(".m4a") {
        ".m4a"
    } else {
        ".mp4"
    }
}

#[derive(Deserialize)]
pub struct SegQuery {
    pub u: String,
}

pub async fn handle_stream_file(
    State(st): State<AppState>,
    AxumPath((id, _leaf)): AxumPath<(String, String)>,
    req_headers: HeaderMap,
) -> Response {
    let Some(route) = st.streams.get(&id) else {
        return (StatusCode::NOT_FOUND, "stream route expired").into_response();
    };
    let base_url = format!("http://127.0.0.1:{}", st.port);
    forward_upstream(&st.streams.http, &route.source_url, &route.headers, &req_headers, Some((&base_url, &id))).await
}

pub async fn handle_stream_seg(
    State(st): State<AppState>,
    AxumPath(id): AxumPath<String>,
    Query(q): Query<SegQuery>,
    req_headers: HeaderMap,
) -> Response {
    proxy_segment(st, id, q, req_headers).await
}

pub async fn handle_stream_seg_leaf(
    State(st): State<AppState>,
    AxumPath((id, _leaf)): AxumPath<(String, String)>,
    Query(q): Query<SegQuery>,
    req_headers: HeaderMap,
) -> Response {
    proxy_segment(st, id, q, req_headers).await
}

async fn proxy_segment(
    st: AppState,
    id: String,
    q: SegQuery,
    req_headers: HeaderMap,
) -> Response {
    let Some(route) = st.streams.get(&id) else {
        return (StatusCode::NOT_FOUND, "stream route expired").into_response();
    };
    let headers = route.headers;
    let base_url = format!("http://127.0.0.1:{}", st.port);
    forward_upstream(&st.streams.http, &q.u, &headers, &req_headers, Some((&base_url, &id))).await
}

async fn forward_upstream(
    http: &Client,
    target_url: &str,
    custom_headers: &HashMap<String, String>,
    req_headers: &HeaderMap,
    hls_rewrite_ctx: Option<(&str, &str)>,
) -> Response {
    let is_m3u8_url = target_url
        .split('?')
        .next()
        .unwrap_or("")
        .to_lowercase()
        .ends_with(".m3u8");
    let mut req = http.get(target_url);
    for (k, v) in custom_headers {
        req = req.header(k.as_str(), v.as_str());
    }
    if !is_m3u8_url {
        if let Some(range) = req_headers.get(axum::http::header::RANGE) {
            if let Ok(r_str) = range.to_str() {
                req = req.header("Range", r_str);
            }
        }
    }
    let resp = match req.send().await {
        Ok(r) => r,
        Err(e) => return (StatusCode::BAD_GATEWAY, format!("upstream error: {}", e)).into_response(),
    };

    let status = StatusCode::from_u16(resp.status().as_u16()).unwrap_or(StatusCode::BAD_GATEWAY);
    let ct = resp
        .headers()
        .get(reqwest::header::CONTENT_TYPE)
        .and_then(|v| v.to_str().ok())
        .unwrap_or("application/octet-stream")
        .to_string();

    if let Some((base_url, route_id)) = hls_rewrite_ctx {
        if status.is_success() && (ct.to_lowercase().contains("mpegurl") || is_m3u8_url) {
            let final_url = resp.url().clone();
            let text = resp.text().await.unwrap_or_default();
            let rewritten = rewrite_m3u8(&text, &final_url, base_url, route_id);
            return (
                status,
                [("content-type", "application/vnd.apple.mpegurl; charset=utf-8")],
                rewritten,
            )
                .into_response();
        }
    }

    let mut out_headers = HeaderMap::new();
    for name in ["content-type", "content-length", "content-range", "accept-ranges"] {
        if let Some(val) = resp.headers().get(name) {
            if let (Ok(hn), Ok(hv)) = (
                HeaderName::from_bytes(name.as_bytes()),
                HeaderValue::from_bytes(val.as_bytes()),
            ) {
                out_headers.insert(hn, hv);
            }
        }
    }
    let stream = resp.bytes_stream().map_err(std::io::Error::other);
    (status, out_headers, Body::from_stream(stream)).into_response()
}

fn rewrite_m3u8(body: &str, base: &Url, proxy_base: &str, route_id: &str) -> String {
    let mut out = String::with_capacity(body.len() + 256);
    for line in body.lines() {
        let trimmed = line.trim();
        if trimmed.is_empty() {
            out.push('\n');
            continue;
        }
        if trimmed.starts_with('#') {
            if let Some(pos) = trimmed.find("URI=\"") {
                let start = pos + 5;
                if let Some(end_rel) = trimmed[start..].find('"') {
                    let raw_uri = &trimmed[start..start + end_rel];
                    let proxied = proxify_uri(base, raw_uri, proxy_base, route_id);
                    out.push_str(&trimmed[..start]);
                    out.push_str(&proxied);
                    out.push_str(&trimmed[start + end_rel..]);
                    out.push('\n');
                    continue;
                }
            }
            out.push_str(trimmed);
            out.push('\n');
        } else {
            out.push_str(&proxify_uri(base, trimmed, proxy_base, route_id));
            out.push('\n');
        }
    }
    out
}

fn safe_seg_leaf(resolved: &str) -> String {
    let path_str = Url::parse(resolved)
        .map(|u| u.path().to_string())
        .unwrap_or_else(|_| resolved.split('?').next().unwrap_or("").to_string());
    let seg = path_str.rsplit('/').next().unwrap_or("").trim();
    let clean: String = seg
        .chars()
        .filter(|c| c.is_ascii_alphanumeric() || *c == '.' || *c == '_' || *c == '-')
        .collect();
    if clean.is_empty() || !clean.contains('.') {
        "chunk.ts".to_string()
    } else {
        clean
    }
}

fn proxify_uri(base: &Url, raw: &str, proxy_base: &str, route_id: &str) -> String {
    let resolved = base.join(raw).map(|u| u.to_string()).unwrap_or_else(|_| raw.to_string());
    let leaf = safe_seg_leaf(&resolved);
    let enc: String = url::form_urlencoded::byte_serialize(resolved.as_bytes()).collect();
    format!("{}/stream/{}/seg/{}?u={}", proxy_base, route_id, leaf, enc)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_rewrite_m3u8_preserves_extensions() {
        let base = Url::parse("https://pull-hls.example.com/live/stream.m3u8?auth=1").unwrap();
        let playlist = "#EXTM3U\n#EXTINF:2.0,\nseg001.ts?t=123\n#EXT-X-MAP:URI=\"init.mp4\"\nsub/index.m3u8?k=2\n";
        let rewritten = rewrite_m3u8(playlist, &base, "http://127.0.0.1:18080", "rs-9");
        assert!(rewritten.contains("http://127.0.0.1:18080/stream/rs-9/seg/seg001.ts?u="));
        assert!(rewritten.contains("http://127.0.0.1:18080/stream/rs-9/seg/init.mp4?u="));
        assert!(rewritten.contains("http://127.0.0.1:18080/stream/rs-9/seg/index.m3u8?u="));
    }
}
