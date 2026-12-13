use std::collections::HashMap;
use std::net::SocketAddr;
use std::sync::Arc;

use axum::extract::{Query, Request, State};
use axum::http::StatusCode;
use axum::middleware::{self, Next};
use axum::response::{IntoResponse, Response};
use axum::routing::{get, post};
use axum::{Json, Router};
use once_cell::sync::OnceCell;
use parking_lot::Mutex;
use rand::RngCore;
use serde::Deserialize;
use serde_json::json;
use tokio::runtime::Runtime;
use tokio::sync::oneshot;

use crate::douyin::client::{dy_tabs, DouyinClient, DyCookie, DOUYIN_UA};
use crate::proxy::{handle_stream_file, handle_stream_seg, handle_stream_seg_leaf, StreamRegistry};

pub struct CoreStateInner {
    pub port: u16,
    pub token: String,
    pub dy: DouyinClient,
    pub streams: StreamRegistry,
}

pub type AppState = Arc<CoreStateInner>;

struct RunningServer {
    port: u16,
    token: String,
    state: AppState,
    shutdown_tx: Option<oneshot::Sender<()>>,
}

static RUNTIME: OnceCell<Runtime> = OnceCell::new();
static SERVER: Mutex<Option<RunningServer>> = Mutex::new(None);

fn get_runtime() -> Result<&'static Runtime, String> {
    RUNTIME
        .get_or_try_init(|| {
            tokio::runtime::Builder::new_multi_thread()
                .enable_all()
                .thread_name("mydouyin-rust")
                .build()
                .map_err(|e| e.to_string())
        })
}

pub fn start(files_dir: &str, _cache_dir: &str) -> Result<(u16, String), String> {
    let mut guard = SERVER.lock();
    if let Some(ref running) = *guard {
        return Ok((running.port, running.token.clone()));
    }

    let rt = get_runtime()?;
    let dy = DouyinClient::new(files_dir)?;
    let streams = StreamRegistry::new(16);

    let mut tok_bytes = [0u8; 24];
    rand::thread_rng().fill_bytes(&mut tok_bytes);
    let token = hex::encode(tok_bytes);

    let listener = rt.block_on(async {
        tokio::net::TcpListener::bind(SocketAddr::from(([127, 0, 0, 1], 0))).await
    }).map_err(|e| e.to_string())?;
    let port = listener.local_addr().map_err(|e| e.to_string())?.port();

    let state = Arc::new(CoreStateInner {
        port,
        token: token.clone(),
        dy,
        streams,
    });

    let app = build_router(state.clone());
    let (tx, rx) = oneshot::channel::<()>();

    rt.spawn(async move {
        let _ = axum::serve(listener, app)
            .with_graceful_shutdown(async {
                let _ = rx.await;
            })
            .await;
    });

    *guard = Some(RunningServer {
        port,
        token: token.clone(),
        state,
        shutdown_tx: Some(tx),
    });

    Ok((port, token))
}

pub fn stop() {
    let mut guard = SERVER.lock();
    if let Some(mut running) = guard.take() {
        running.state.streams.release_all();
        if let Some(tx) = running.shutdown_tx.take() {
            let _ = tx.send(());
        }
    }
}

fn build_router(state: AppState) -> Router {
    let api = Router::new()
        .route("/api/health", get(handle_health))
        .route("/api/image", get(handle_image))
        .route("/api/stream/release", post(handle_stream_release))
        // Douyin
        .route("/api/dy/feed", get(handle_dy_feed))
        .route("/api/dy/picks", get(handle_dy_picks))
        .route("/api/dy/search", get(handle_dy_search))
        .route("/api/dy/hot", get(handle_dy_hot))
        .route("/api/dy/video", get(handle_dy_video))
        .route("/api/dy/play", post(handle_dy_play))
        .route("/api/dy/comments", get(handle_dy_comments))
        .route("/api/dy/replies", get(handle_dy_replies))
        .route("/api/dy/danmaku", get(handle_dy_danmaku))
        .route("/api/dy/live/list", get(handle_dy_live_list))
        .route("/api/dy/live/play", post(handle_dy_live_play))
        .route("/api/dy/user", get(handle_dy_user))
        .route("/api/dy/self", get(handle_dy_self))
        .route("/api/dy/cookies", post(handle_dy_cookies))
        .route("/api/dy/qr/start", get(handle_dy_qr_start))
        .route("/api/dy/qr/poll", get(handle_dy_qr_poll))
        .route("/api/dy/logout", post(handle_dy_logout))
        .layer(middleware::from_fn_with_state(state.clone(), auth_middleware));

    Router::new()
        .merge(api)
        .route("/stream/:id/seg/*leaf", get(handle_stream_seg_leaf))
        .route("/stream/:id/seg", get(handle_stream_seg))
        .route("/stream/:id/:leaf", get(handle_stream_file))
        .with_state(state)
}

async fn auth_middleware(State(st): State<AppState>, req: Request, next: Next) -> Response {
    let path = req.uri().path();
    let header_tok = req
        .headers()
        .get("X-Core-Token")
        .and_then(|v| v.to_str().ok())
        .unwrap_or("");
    let ok = if header_tok == st.token {
        true
    } else if path == "/api/image" {
        req.uri()
            .query()
            .and_then(|q| {
                url::form_urlencoded::parse(q.as_bytes())
                    .find(|(k, _)| k == "token")
                    .map(|(_, v)| v.into_owned())
            })
            .map(|t| t == st.token)
            .unwrap_or(false)
    } else {
        false
    };
    if !ok {
        return err_json(StatusCode::UNAUTHORIZED, "unauthorized");
    }
    next.run(req).await
}

fn err_json(status: StatusCode, msg: impl Into<String>) -> Response {
    (status, Json(json!({ "error": msg.into() }))).into_response()
}

async fn handle_health(State(st): State<AppState>) -> impl IntoResponse {
    Json(json!({
        "ok": true,
        "engine": "rust",
        "port": st.port,
    }))
}

#[derive(Deserialize)]
struct ImageQuery {
    src: String,
    url: String,
}

async fn handle_image(State(st): State<AppState>, Query(q): Query<ImageQuery>) -> Response {
    let raw = q.url.trim();
    if raw.is_empty() {
        return err_json(StatusCode::BAD_REQUEST, "missing url");
    }
    match q.src.as_str() {
        "dy" | "douyin" => match st.dy.fetch_image(raw).await {
            Ok((bytes, ct)) => (StatusCode::OK, [("content-type", ct.as_str()), ("cache-control", "public, max-age=3600")], bytes).into_response(),
            Err(e) => err_json(StatusCode::BAD_GATEWAY, e),
        },
        other => err_json(StatusCode::BAD_REQUEST, format!("unknown src {}", other)),
    }
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct ReleaseReq {
    route_id: String,
}

async fn handle_stream_release(State(st): State<AppState>, Json(req): Json<ReleaseReq>) -> impl IntoResponse {
    let released = st.streams.release(&req.route_id);
    Json(json!({ "released": released }))
}

// --- Douyin handlers ---

async fn handle_dy_feed(State(st): State<AppState>) -> Response {
    match st.dy.feed().await {
        Ok(items) => Json(json!({ "items": items })).into_response(),
        Err(e) => err_json(StatusCode::BAD_GATEWAY, e),
    }
}

#[derive(Deserialize)]
struct DyPicksQuery {
    #[serde(default)]
    tab: i32,
    #[serde(default)]
    reset: String,
}

async fn handle_dy_picks(State(st): State<AppState>, Query(q): Query<DyPicksQuery>) -> Response {
    match st.dy.picks(q.tab, q.reset == "1").await {
        Ok(items) => Json(json!({ "tabs": dy_tabs(), "items": items })).into_response(),
        Err(e) => err_json(StatusCode::BAD_GATEWAY, e),
    }
}

#[derive(Deserialize)]
struct SearchResetQuery {
    #[serde(default)]
    q: String,
    #[serde(default)]
    reset: String,
}

async fn handle_dy_search(State(st): State<AppState>, Query(q): Query<SearchResetQuery>) -> Response {
    let kw = q.q.trim();
    if kw.is_empty() {
        return err_json(StatusCode::BAD_REQUEST, "missing q");
    }
    match st.dy.search(kw, q.reset == "1").await {
        Ok(items) => Json(json!({ "items": items })).into_response(),
        Err(e) => err_json(StatusCode::BAD_GATEWAY, e),
    }
}

async fn handle_dy_hot(State(st): State<AppState>) -> Response {
    match st.dy.hot_search().await {
        Ok(items) => Json(json!({ "items": items })).into_response(),
        Err(e) => err_json(StatusCode::BAD_GATEWAY, e),
    }
}

#[derive(Deserialize)]
struct IdQuery {
    id: String,
}

async fn handle_dy_video(State(st): State<AppState>, Query(q): Query<IdQuery>) -> Response {
    match st.dy.video(q.id.trim()).await {
        Ok(v) => Json(json!({ "video": v })).into_response(),
        Err(e) => err_json(StatusCode::BAD_GATEWAY, e),
    }
}

#[derive(Deserialize)]
struct DyPlayReq {
    url: String,
}

async fn handle_dy_play(State(st): State<AppState>, Json(req): Json<DyPlayReq>) -> Response {
    let u = req.url.trim().to_string();
    if u.is_empty() {
        return err_json(StatusCode::BAD_REQUEST, "missing url");
    }
    let headers = HashMap::from([
        ("Referer".to_string(), "https://www.douyin.com/".to_string()),
        ("User-Agent".to_string(), DOUYIN_UA.to_string()),
    ]);
    let base = format!("http://127.0.0.1:{}", st.port);
    let (route_id, proxy_url) = st.streams.register_direct(&base, u, headers);
    Json(json!({ "routeId": route_id, "proxyUrl": proxy_url })).into_response()
}

#[derive(Deserialize)]
struct DyCommentsQuery {
    id: String,
    #[serde(default)]
    reset: String,
}

async fn handle_dy_comments(State(st): State<AppState>, Query(q): Query<DyCommentsQuery>) -> Response {
    match st.dy.comments(q.id.trim(), q.reset == "1").await {
        Ok((items, has_more)) => {
            let guest_limited = items.is_empty() && !st.dy.has_session();
            Json(json!({ "items": items, "hasMore": has_more, "guestLimited": guest_limited })).into_response()
        }
        Err(e) => err_json(StatusCode::BAD_GATEWAY, e),
    }
}

#[derive(Deserialize)]
struct DyRepliesQuery {
    id: String,
    cid: String,
    #[serde(default)]
    reset: String,
}

async fn handle_dy_replies(State(st): State<AppState>, Query(q): Query<DyRepliesQuery>) -> Response {
    match st.dy.replies(q.id.trim(), q.cid.trim(), q.reset == "1").await {
        Ok((items, has_more)) => {
            let guest_limited = items.is_empty() && !st.dy.has_session();
            Json(json!({ "items": items, "hasMore": has_more, "guestLimited": guest_limited })).into_response()
        }
        Err(e) => err_json(StatusCode::BAD_GATEWAY, e),
    }
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct DyDanmakuQuery {
    id: String,
    #[serde(default)]
    duration_ms: i64,
}

async fn handle_dy_danmaku(State(st): State<AppState>, Query(q): Query<DyDanmakuQuery>) -> Response {
    match st.dy.danmaku(q.id.trim(), q.duration_ms).await {
        Ok(items) => Json(json!({ "items": items })).into_response(),
        Err(e) => err_json(StatusCode::BAD_GATEWAY, e),
    }
}

#[derive(Deserialize)]
struct ResetQuery {
    #[serde(default)]
    reset: String,
}

async fn handle_dy_live_list(State(st): State<AppState>, Query(q): Query<ResetQuery>) -> Response {
    match st.dy.live_list(q.reset == "1").await {
        Ok(items) => Json(json!({ "items": items })).into_response(),
        Err(e) => err_json(StatusCode::BAD_GATEWAY, e),
    }
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct DyLivePlayReq {
    #[serde(default)]
    web_rid: String,
    #[serde(default)]
    hls_url: String,
    #[serde(default)]
    force_direct: bool,
}

async fn handle_dy_live_play(State(st): State<AppState>, Json(req): Json<DyLivePlayReq>) -> Response {
    let web_rid = req.web_rid.trim();
    let fallback_hls = req.hls_url.trim();
    let referer = if web_rid.is_empty() {
        "https://live.douyin.com/".to_string()
    } else {
        format!("https://live.douyin.com/{}", web_rid)
    };
    let headers = HashMap::from([
        ("Referer".to_string(), referer),
        ("Origin".to_string(), "https://live.douyin.com".to_string()),
        ("User-Agent".to_string(), DOUYIN_UA.to_string()),
    ]);
    let base = format!("http://127.0.0.1:{}", st.port);

    if req.force_direct && !fallback_hls.is_empty() {
        let (route_id, proxy_url) = st.streams.register_direct(&base, fallback_hls.to_string(), headers);
        return Json(json!({ "routeId": route_id, "proxyUrl": proxy_url })).into_response();
    }

    if !web_rid.is_empty() {
        match st.dy.live_room(web_rid).await {
            Ok(v) => {
                let hls = v.live.as_ref().map(|l| l.hls.clone()).unwrap_or_default();
                if !hls.is_empty() {
                    let (route_id, proxy_url) = st.streams.register_direct(&base, hls, headers);
                    return Json(json!({ "routeId": route_id, "proxyUrl": proxy_url, "video": v })).into_response();
                }
                if !fallback_hls.is_empty() {
                    let (route_id, proxy_url) = st.streams.register_direct(&base, fallback_hls.to_string(), headers);
                    return Json(json!({ "routeId": route_id, "proxyUrl": proxy_url, "video": v })).into_response();
                }
                return err_json(StatusCode::BAD_GATEWAY, "no live hls");
            }
            Err(e) => {
                if !fallback_hls.is_empty() {
                    let (route_id, proxy_url) = st.streams.register_direct(&base, fallback_hls.to_string(), headers);
                    return Json(json!({ "routeId": route_id, "proxyUrl": proxy_url })).into_response();
                }
                return err_json(StatusCode::BAD_GATEWAY, e);
            }
        }
    }

    if !fallback_hls.is_empty() {
        let (route_id, proxy_url) = st.streams.register_direct(&base, fallback_hls.to_string(), headers);
        return Json(json!({ "routeId": route_id, "proxyUrl": proxy_url })).into_response();
    }

    err_json(StatusCode::BAD_GATEWAY, "no live stream url")
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct DyUserQuery {
    sec_uid: String,
}

async fn handle_dy_user(State(st): State<AppState>, Query(q): Query<DyUserQuery>) -> Response {
    match st.dy.user_profile(q.sec_uid.trim()).await {
        Ok(u) => Json(json!({ "user": u, "items": [] })).into_response(),
        Err(e) => err_json(StatusCode::BAD_GATEWAY, e),
    }
}

async fn handle_dy_self(State(st): State<AppState>) -> Response {
    match st.dy.self_profile().await {
        Ok(u) => Json(json!({ "loggedIn": true, "user": u })).into_response(),
        Err(e) => Json(json!({ "loggedIn": false, "error": e })).into_response(),
    }
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct DyCookiesReq {
    #[serde(default)]
    cookie_string: String,
    #[serde(default)]
    cookies: Vec<DyCookie>,
}

async fn handle_dy_cookies(State(st): State<AppState>, Json(req): Json<DyCookiesReq>) -> Response {
    let saved_res = if !req.cookies.is_empty() {
        st.dy.save_cookies(&req.cookies)
    } else {
        st.dy.save_cookie_string(&req.cookie_string)
    };
    let logged_flag = match saved_res {
        Ok(f) => f,
        Err(e) => return err_json(StatusCode::BAD_REQUEST, e),
    };
    match st.dy.self_profile().await {
        Ok(u) => Json(json!({ "saved": true, "loggedIn": true, "user": u })).into_response(),
        Err(e) => Json(json!({ "saved": true, "loggedIn": logged_flag, "error": e })).into_response(),
    }
}

async fn handle_dy_qr_start(State(st): State<AppState>) -> Response {
    match st.dy.qr_start().await {
        Ok(q) => Json(json!({ "qrcode": q.qrcode, "token": q.token })).into_response(),
        Err(e) => err_json(StatusCode::BAD_GATEWAY, e),
    }
}

#[derive(Deserialize)]
struct TokenQuery {
    token: String,
}

async fn handle_dy_qr_poll(State(st): State<AppState>, Query(q): Query<TokenQuery>) -> Response {
    match st.dy.qr_poll(q.token.trim()).await {
        Ok(s) => Json(json!({ "status": s.status, "loggedIn": s.logged_in, "hasSession": st.dy.has_session() }))
            .into_response(),
        Err(e) => err_json(StatusCode::BAD_GATEWAY, e),
    }
}

async fn handle_dy_logout(State(st): State<AppState>) -> Response {
    match st.dy.logout() {
        Ok(()) => Json(json!({ "ok": true })).into_response(),
        Err(e) => err_json(StatusCode::BAD_REQUEST, e),
    }
}


