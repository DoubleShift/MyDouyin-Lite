use std::collections::{HashMap, HashSet};
use std::path::PathBuf;
use std::sync::atomic::{AtomicI32, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

use parking_lot::RwLock;
use rand::Rng;
use reqwest::Client;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use url::form_urlencoded;

use super::abogus::Signer;

pub const DOUYIN_UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36";

const BASE_QUERY: &str = "device_platform=webapp&aid=6383&channel=channel_pc_web&pc_client_type=1&version_code=190500&version_name=19.5.0&cookie_enabled=true&screen_width=1920&screen_height=1080&browser_language=zh-CN&browser_platform=Win32&browser_name=Chrome&browser_version=130.0.0.0&browser_online=true&engine_name=Blink&engine_version=130.0.0.0&os_name=Windows&os_version=10&cpu_core_num=8&device_memory=8&platform=PC";

const ALNUM: &[u8] = b"0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
const TOKEN_CHARS: &[u8] = b"0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz-_";

pub fn dy_tabs() -> Vec<DyTab> {
    vec![
        (0, "全部"),
        (100000, "公开课"),
        (300205, "游戏"),
        (300206, "二次元"),
        (300209, "音乐"),
        (300215, "影视"),
        (300204, "美食"),
        (300213, "知识"),
        (300214, "小剧场"),
        (300216, "生活vlog"),
        (300207, "体育"),
        (300221, "旅行"),
        (300217, "亲子"),
        (300220, "动物"),
        (300219, "三农"),
        (300218, "汽车"),
        (300222, "美妆穿搭"),
    ]
    .into_iter()
    .map(|(id, name)| DyTab {
        id,
        name: name.to_string(),
    })
    .collect()
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DyCookie {
    pub name: String,
    pub value: String,
    #[serde(default)]
    pub domain: String,
    #[serde(default)]
    pub path: String,
    #[serde(default)]
    pub expires: i64,
    #[serde(default)]
    pub secure: bool,
    #[serde(default, rename = "httpOnly")]
    pub http_only: bool,
}

#[derive(Debug, Clone, Default)]
struct LoginState {
    cookie: String,
    /// 游客期从抖音首页抓到的 Cookie（msToken/odin_tt 等），只留内存
    guest_cookie: String,
    uifid: String,
    ms_token: String,
    verify_fp: String,
    webid: String,
    has_session: bool,
    bootstrapped: bool,
}

/// 各接口对应的网页来源页，抖音会校验 Referer 是否像真实浏览器
fn referer_for(path: &str) -> &'static str {
    match path {
        "/aweme/v1/web/tab/feed/" | "/aweme/v1/web/home/channel/setting/" | "/aweme/v1/web/commit/dislike/item/" => {
            "https://www.douyin.com/?recommend=1"
        }
        "/aweme/v1/web/aweme/detail/" | "/aweme/v1/web/history/write/" => "https://www.douyin.com/",
        p if p.starts_with("/aweme/v1/web/comment/")
            || p.starts_with("/aweme/v1/web/aweme/related/")
            || p.starts_with("/aweme/v1/web/danmaku/") =>
        {
            "https://www.douyin.com/video/"
        }
        "/aweme/v1/web/user/profile/self/" => "https://www.douyin.com/user/self",
        "/aweme/v1/web/follow/feed/" => "https://www.douyin.com/follow",
        p if p.contains("collection") || p.starts_with("/aweme/v1/web/mix/") || p.starts_with("/aweme/v1/web/series/") => {
            "https://www.douyin.com/collection/"
        }
        p if p.contains("search") || p.contains("suggest_words") || p.contains("seo/inner") => "https://www.douyin.com/search/",
        p if p.starts_with("/webcast/") => "https://live.douyin.com/",
        _ => "https://www.douyin.com/",
    }
}

const PASSPORT_QUERY: &str = "service=https%3A%2F%2Fwww.douyin.com&need_short_url=true&device_platform=web_app&aid=6383&account_sdk_source=web&language=zh-CN";

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DyTab {
    pub id: i32,
    pub name: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DyPhoto {
    pub url: String,
    pub fallback_url: String,
    pub width: i32,
    pub height: i32,
    #[serde(skip_serializing_if = "String::is_empty", default)]
    pub live_video_url: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DyAlbum {
    pub photos: Vec<DyPhoto>,
    pub music_url: String,
    pub music_title: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DyLiveInfo {
    pub room_id: String,
    pub web_rid: String,
    pub hls: String,
    pub default_quality: String,
    pub viewers: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DyQuality {
    pub name: String,
    pub play_url: String,
    pub size: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DyVideo {
    pub id: String,
    pub desc: String,
    pub author: String,
    pub author_id: String,
    pub author_uid: String,
    pub play_url: String,
    pub width: i32,
    pub height: i32,
    /// 画面比例标记（如 1080p / 720p / 1280），宽高缺失时用来判断横竖屏
    #[serde(default)]
    pub ratio: String,
    pub duration_ms: i64,
    pub likes: i64,
    pub comments: i64,
    pub collects: i64,
    pub shares: i64,
    pub cover: String,
    pub poster: String,
    pub wide_cover: String,
    pub avatar: String,
    pub created_at: i64,
    pub is_album: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub album: Option<DyAlbum>,
    pub is_live: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub live: Option<DyLiveInfo>,
    #[serde(skip_serializing_if = "Vec::is_empty", default)]
    pub qualities: Vec<DyQuality>,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DyComment {
    pub id: String,
    pub author: String,
    pub author_id: String,
    pub avatar: String,
    pub text: String,
    pub place: String,
    pub reply_to: String,
    pub likes: i64,
    pub replies: i64,
    pub created_at: i64,
    pub pics: Vec<String>,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DyUser {
    pub id: String,
    pub uid: String,
    pub name: String,
    pub signature: String,
    pub avatar: String,
    pub following: i64,
    pub followers: i64,
    pub liked: i64,
    pub works: i64,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DyQrStart {
    pub qrcode: String,
    pub token: String,
}

/// status: 1 待扫码，2 已扫待确认，3 已确认，其它为过期/失败
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DyQrStatus {
    pub status: i64,
    pub logged_in: bool,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DyDanmaku {
    pub id: String,
    pub at_ms: i64,
    pub text: String,
    pub mode: i32,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DyHotItem {
    pub word: String,
    pub value: i64,
}

#[derive(Default)]
pub struct PagerCursors {
    pub picks: HashMap<i32, i32>,
    pub search: HashMap<String, (i32, String)>,
    pub comments: HashMap<String, i32>,
    pub replies: HashMap<String, i32>,
    pub live_seen: HashSet<String>,
}

pub struct DouyinClient {
    http: Client,
    /// 不自动跟随跳转的客户端：登录时要逐步收 Set-Cookie
    http_plain: Client,
    signer: Signer,
    cookie_path: PathBuf,
    login: RwLock<LoginState>,
    refresh: AtomicI32,
    pub cursors: RwLock<PagerCursors>,
}

impl DouyinClient {
    pub fn new(files_dir: &str) -> Result<Self, String> {
        let http = Client::builder()
            .user_agent(DOUYIN_UA)
            .timeout(std::time::Duration::from_secs(20))
            .build()
            .map_err(|e| e.to_string())?;
        let http_plain = Client::builder()
            .user_agent(DOUYIN_UA)
            .timeout(std::time::Duration::from_secs(20))
            .redirect(reqwest::redirect::Policy::none())
            .build()
            .map_err(|e| e.to_string())?;

        let cookie_path = PathBuf::from(files_dir)
            .join("config")
            .join("Douyin")
            .join("cookies.json");

        let cli = Self {
            http,
            http_plain,
            signer: Signer::new(DOUYIN_UA),
            cookie_path,
            login: RwLock::new(LoginState::default()),
            refresh: AtomicI32::new(0),
            cursors: RwLock::new(PagerCursors::default()),
        };
        cli.load_cookies_from_disk();
        Ok(cli)
    }

    fn load_cookies_from_disk(&self) {
        if let Ok(raw) = std::fs::read_to_string(&self.cookie_path) {
            if let Ok(cs) = serde_json::from_str::<Vec<DyCookie>>(&raw) {
                let st = login_from_cookies(&cs);
                *self.login.write() = st;
            }
        }
    }

    pub async fn ensure_anonymous_if_needed(&self) {
        let empty = self.login.read().cookie.is_empty();
        if !empty {
            return;
        }
        let body = r#"{"region":"cn","aid":1768,"needFid":false,"service":"www.ixigua.com","migrate_info":{"ticket":"","source":"node"},"cbUrlProtocol":"https","union":true}"#;
        if let Ok(resp) = self
            .http
            .post("https://ttwid.bytedance.com/ttwid/union/register/")
            .header("Content-Type", "application/json")
            .body(body)
            .send()
            .await
        {
            let mut pairs = Vec::new();
            for val in resp.headers().get_all(reqwest::header::SET_COOKIE) {
                if let Ok(s) = val.to_str() {
                    if let Some(kv) = s.split(';').next() {
                        if kv.contains("ttwid=") {
                            pairs.push(kv.trim().to_string());
                        }
                    }
                }
            }
            if !pairs.is_empty() {
                let mut l = self.login.write();
                if l.cookie.is_empty() {
                    l.cookie = pairs.join("; ");
                }
            }
        }
        let bootstrapped = self.login.read().bootstrapped;
        if !bootstrapped {
            self.bootstrap_guest().await;
        }
    }

    /// 像真实浏览器一样先逛一次抖音首页：收集 Set-Cookie，并从页面里取
    /// msToken / odin_tt / user_unique_id(webid)，让后续请求的游客身份更完整。
    async fn bootstrap_guest(&self) {
        {
            let mut l = self.login.write();
            // 先置位，失败也不反复重试
            l.bootstrapped = true;
        }
        let (base, guest, fp) = {
            let l = self.login.read();
            (l.cookie.clone(), l.guest_cookie.clone(), l.verify_fp.clone())
        };
        let cookie = cookie_merge(&base, &guest);
        let ua_fp = if fp.is_empty() { self.new_verify_fp() } else { fp };
        let resp = self
            .http
            .get("https://www.douyin.com/?recommend=1")
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .header("sec-fetch-site", "none")
            .header("sec-fetch-mode", "navigate")
            .header("sec-fetch-dest", "document")
            .header("sec-ch-ua-platform", "\"Windows\"")
            .header("sec-ch-ua-mobile", "?0")
            .header("Upgrade-Insecure-Requests", "1")
            .header("Cookie", &cookie)
            .send()
            .await;
        let resp = match resp {
            Ok(r) if r.status().is_success() => r,
            _ => return,
        };

        let mut got: Vec<String> = Vec::new();
        for val in resp.headers().get_all(reqwest::header::SET_COOKIE) {
            if let Some(kv) = val.to_str().ok().and_then(|s| s.split(';').next()) {
                let kv = kv.trim();
                if kv.contains('=') && !kv.is_empty() {
                    got.push(kv.to_string());
                }
            }
        }
        let body = resp.text().await.unwrap_or_default();
        // 页面里内嵌的 JSON 同时会出现 "msToken" 和转义形态 \"msToken\"，两种都认
        for key in ["msToken", "odin_tt"] {
            let already = got.iter().any(|kv| kv.starts_with(&format!("{}=", key)))
                || cookie.split(';').any(|p| p.trim().starts_with(&format!("{}=", key)));
            if !already {
                if let Some(v) = extract_json_string(&body, key) {
                    got.push(format!("{}={}", key, v));
                }
            }
        }
        let webid = extract_json_string(&body, "user_unique_id")
            .filter(|v| !v.is_empty() && v.chars().all(|c| c.is_ascii_digit()));

        let mut l = self.login.write();
        if l.verify_fp.is_empty() {
            l.verify_fp = ua_fp;
        }
        let merged = cookie_merge(&l.guest_cookie, &got.join("; "));
        l.guest_cookie = merged;
        if l.webid.is_empty() {
            l.webid = webid.unwrap_or_default();
        }
    }

    fn new_verify_fp(&self) -> String {
        let ms = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default()
            .as_millis() as u64;
        format!(
            "verify_{}_{}_{}_{}_{}_{}",
            to_base36(ms),
            rand_str(8, ALNUM),
            rand_str(4, ALNUM),
            rand_str(4, ALNUM),
            rand_str(4, ALNUM),
            rand_str(12, ALNUM)
        )
    }

    pub fn logout(&self) -> Result<(), String> {
        let _ = std::fs::remove_file(&self.cookie_path);
        *self.login.write() = LoginState::default();
        Ok(())
    }

    /// 扫码登录第一步：向抖音通行证申请二维码
    pub async fn qr_start(&self) -> Result<DyQrStart, String> {
        let fp = {
            let l = self.login.read();
            if l.verify_fp.is_empty() { self.new_verify_fp() } else { l.verify_fp.clone() }
        };
        let url = format!(
            "https://www.douyin.com/passport/web/get_qrcode/?{}&verify_ticket=&fp={}",
            PASSPORT_QUERY,
            url_enc(&fp)
        );
        let resp = self
            .http
            .get(&url)
            .header("Referer", "https://www.douyin.com/")
            .send()
            .await
            .map_err(|e| e.to_string())?;
        let val: Value = resp.json().await.map_err(|e| e.to_string())?;
        let data = val.get("data").cloned().unwrap_or(Value::Null);
        // 出错时是 error_code + description（如 4031：访问被判定为安全风险）
        let err_code = data.get("error_code").and_then(|v| v.as_i64()).unwrap_or(0);
        if err_code != 0 {
            let msg = data.get("description").and_then(|v| v.as_str()).unwrap_or("申请二维码失败");
            return Err(format!("dy qr: {} ({})", msg, err_code));
        }
        // 二维码地址在 qrcode_index_url；个别版本 qrcode 里直接给 base64
        let qrcode = {
            let a = str_field(&data, "qrcode_index_url");
            if a.is_empty() { str_field(&data, "qrcode") } else { a }
        };
        let token = str_field(&data, "token");
        if qrcode.is_empty() || token.is_empty() {
            return Err("dy qr: 二维码数据为空".to_string());
        }
        Ok(DyQrStart { qrcode, token })
    }

    /// 扫码登录第二步：轮询扫码状态。确认后顺着跳转把登录 Cookie 收齐并落盘。
    pub async fn qr_poll(&self, token: &str) -> Result<DyQrStatus, String> {
        let fp = self.login.read().verify_fp.clone();
        let url = format!(
            "https://www.douyin.com/passport/web/check_qrconnect/?{}&verify_ticket=&fp={}&token={}&is_frontier=false",
            PASSPORT_QUERY,
            url_enc(&fp),
            url_enc(token)
        );
        let resp = self
            .http
            .get(&url)
            .header("Referer", "https://www.douyin.com/")
            .send()
            .await
            .map_err(|e| e.to_string())?;
        let val: Value = resp.json().await.map_err(|e| e.to_string())?;
        let data = val.get("data").cloned().unwrap_or(Value::Null);
        let status = data.get("status").and_then(|v| v.as_i64()).unwrap_or(0);
        let redirect_url = str_field(&data, "redirect_url");

        let mut collected: Vec<String> = Vec::new();
        if status == 3 && !redirect_url.is_empty() {
            // 手动跟随跳转，每一步的 Set-Cookie 都要收
            let (base, guest) = {
                let l = self.login.read();
                (l.cookie.clone(), l.guest_cookie.clone())
            };
            let mut cookie = cookie_merge(&base, &guest);
            let mut next = redirect_url;
            for _ in 0..8 {
                let resp = self
                    .http_plain
                    .get(&next)
                    .header("User-Agent", DOUYIN_UA)
                    .header("Referer", "https://www.douyin.com/")
                    .header("Cookie", &cookie)
                    .send()
                    .await
                    .map_err(|e| e.to_string())?;
                for val in resp.headers().get_all(reqwest::header::SET_COOKIE) {
                    if let Some(kv) = val.to_str().ok().and_then(|s| s.split(';').next()) {
                        let kv = kv.trim().to_string();
                        if kv.contains('=') {
                            collected.push(kv);
                        }
                    }
                }
                let loc = resp
                    .headers()
                    .get(reqwest::header::LOCATION)
                    .and_then(|v| v.to_str().ok())
                    .map(|s| s.to_string());
                cookie = cookie_merge(&cookie, &collected.join("; "));
                match loc {
                    Some(l) if !l.is_empty() => next = l,
                    _ => break,
                }
            }
            // 再访问一次账号信息页，补齐剩余的会话 Cookie
            if let Ok(resp) = self
                .http_plain
                .get("https://www.douyin.com/passport/web/account/info/")
                .header("User-Agent", DOUYIN_UA)
                .header("Referer", "https://www.douyin.com/")
                .header("Cookie", &cookie)
                .send()
                .await
            {
                for val in resp.headers().get_all(reqwest::header::SET_COOKIE) {
                    if let Some(kv) = val.to_str().ok().and_then(|s| s.split(';').next()) {
                        let kv = kv.trim().to_string();
                        if kv.contains('=') {
                            collected.push(kv);
                        }
                    }
                }
            }
        }

        let logged_in = !collected.is_empty() && self.finish_login(&collected)?;
        Ok(DyQrStatus { status, logged_in })
    }

    /// 把登录跳转收到的 Cookie 与现有游客 Cookie 合并落盘
    fn finish_login(&self, collected: &[String]) -> Result<bool, String> {
        let (base, guest) = {
            let l = self.login.read();
            (l.cookie.clone(), l.guest_cookie.clone())
        };
        let merged = cookie_merge(&cookie_merge(&base, &guest), &collected.join("; "));
        let mut names = Vec::new();
        for part in merged.split(';') {
            let part = part.trim();
            if part.is_empty() {
                continue;
            }
            if let Some((k, v)) = part.split_once('=') {
                names.push(DyCookie {
                    name: k.trim().to_string(),
                    domain: ".douyin.com".to_string(),
                    path: "/".to_string(),
                    value: v.trim().to_string(),
                    expires: 0,
                    secure: false,
                    http_only: false,
                });
            }
        }
        let mut l = self.login.write();
        // 游客 Cookie 已并入登录态，内存里的副本清掉
        l.guest_cookie = String::new();
        l.bootstrapped = true;
        drop(l);
        self.save_cookies(&names)
    }

    pub async fn check_login(&self) -> Result<DyUser, String> {
        self.self_profile().await
    }

    pub fn has_session(&self) -> bool {
        self.login.read().has_session
    }

    pub fn save_cookies(&self, cs: &[DyCookie]) -> Result<bool, String> {
        if let Some(parent) = self.cookie_path.parent() {
            std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
        }
        let raw = serde_json::to_string(cs).map_err(|e| e.to_string())?;
        std::fs::write(&self.cookie_path, raw).map_err(|e| e.to_string())?;
        let st = login_from_cookies(cs);
        let logged_in = st.has_session;
        *self.login.write() = st;
        Ok(logged_in)
    }

    pub fn save_cookie_string(&self, raw: &str) -> Result<bool, String> {
        let mut cookies = Vec::new();
        for part in raw.split(';') {
            let trimmed = part.trim();
            if trimmed.is_empty() {
                continue;
            }
            if let Some((k, v)) = trimmed.split_once('=') {
                let k = k.trim();
                let v = v.trim();
                if !k.is_empty() {
                    cookies.push(DyCookie {
                        name: k.to_string(),
                        value: v.to_string(),
                        domain: ".douyin.com".to_string(),
                        path: "/".to_string(),
                        expires: 0,
                        secure: false,
                        http_only: false,
                    });
                }
            }
        }
        if cookies.is_empty() {
            return Err("no cookies provided".to_string());
        }
        self.save_cookies(&cookies)
    }

    async fn call(&self, method: &str, path: &str, extra: &str, body: &str) -> Result<Vec<u8>, String> {
        self.call_with_referer(method, path, extra, body, None).await
    }

    async fn call_with_referer(
        &self,
        method: &str,
        path: &str,
        extra: &str,
        body: &str,
        referer: Option<&str>,
    ) -> Result<Vec<u8>, String> {
        self.ensure_anonymous_if_needed().await;
        let (base, guest, saved_fp, uifid, saved_ms, webid) = {
            let l = self.login.read();
            (
                l.cookie.clone(),
                l.guest_cookie.clone(),
                l.verify_fp.clone(),
                l.uifid.clone(),
                l.ms_token.clone(),
                l.webid.clone(),
            )
        };

        let fp = if saved_fp.is_empty() { self.new_verify_fp() } else { saved_fp };

        let mut q = format!(
            "{}&verifyFp={}&fp={}",
            BASE_QUERY,
            url_enc(&fp),
            url_enc(&fp)
        );
        if !webid.is_empty() {
            q.push_str(&format!("&webid={}", webid));
        }
        if !extra.is_empty() {
            q.push('&');
            q.push_str(extra);
        }
        // msToken 优先用真实抓到的，没有才随机凑一个
        let cookie_jar = cookie_merge(&base, &guest);
        let real_ms = cookie_jar
            .split(';')
            .filter_map(|p| p.trim().strip_prefix("msToken="))
            .next()
            .filter(|v| v.len() >= 100)
            .map(|v| v.to_string())
            .unwrap_or(saved_ms);
        let ms_token = if real_ms.is_empty() { rand_str(107, TOKEN_CHARS) } else { real_ms };
        q.push_str("&msToken=");
        q.push_str(&url_enc(&ms_token));
        let sig = self.signer.sign(&q, body);
        q.push_str("&a_bogus=");
        q.push_str(&url_enc(&sig));

        let url = format!("https://www.douyin.com{}?{}", path, q);
        let referer = referer
            .map(|r| r.to_string())
            .unwrap_or_else(|| referer_for(path).to_string());
        let mut req = if method == "POST" {
            self.http
                .post(&url)
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .body(body.to_string())
        } else {
            self.http.get(&url)
        };
        let mut cookie = cookie_merge(&cookie_jar, &format!("msToken={}", ms_token));
        if !uifid.is_empty() {
            cookie = cookie_merge(&cookie, &format!("uifid={}", uifid));
        }
        req = req
            .header("User-Agent", DOUYIN_UA)
            .header("Referer", &referer)
            .header("Cookie", &cookie);
        if !uifid.is_empty() {
            req = req
                .header("uifid", &uifid)
                .header("x-tt-argus", "1");
        }

        let resp = req.send().await.map_err(|e| e.to_string())?;
        if !resp.status().is_success() {
            return Err(format!("dy: {} HTTP {}", path, resp.status()));
        }
        // 抖音网关层错误码，非 0 表示请求没到业务逻辑就被拒了
        if let Some(code) = resp
            .headers()
            .get("bd-tt-error-code")
            .and_then(|v| v.to_str().ok())
        {
            if !code.is_empty() && code != "0" {
                // 2483 在网关层就代表“需要登录”，请求根本没到业务接口
                if code == "2483" || code == "2154" {
                    return Err(format!("dy: {} gateway status {} need_login", path, code));
                }
                return Err(format!("dy: {} gateway status {}", path, code));
            }
        }
        if resp.headers().contains_key("X-Vc-Bdturing-Parameters") {
            return Err("抖音要求先完成验证".to_string());
        }
        let bytes = resp.bytes().await.map_err(|e| e.to_string())?;
        Ok(bytes.to_vec())
    }

    async fn get_json(&self, method: &str, path: &str, extra: &str) -> Result<Value, String> {
        self.get_json_with_referer(method, path, extra, None).await
    }

    async fn get_json_with_referer(
        &self,
        method: &str,
        path: &str,
        extra: &str,
        referer: Option<&str>,
    ) -> Result<Value, String> {
        let bytes = self.call_with_referer(method, path, extra, "", referer).await?;
        if bytes.is_empty() {
            return Err("抖音返回空响应（可能需要验证或登录）".to_string());
        }
        let val: Value = serde_json::from_slice(&bytes).map_err(|e| format!("dy json: {}", e))?;
        let code = val.get("status_code").and_then(|v| v.as_i64()).unwrap_or(0);
        if code != 0 {
            // 2483 / 2154 是抖音“需要登录”的信号，单独标出来给上层换提示
            if code == 2483 || code == 2154 {
                return Err(format!("dy: {} status {} need_login", path, code));
            }
            return Err(format!("dy: {} status {}", path, code));
        }
        Ok(val)
    }

    pub async fn feed(&self) -> Result<Vec<DyVideo>, String> {
        let idx = self.refresh.fetch_add(1, Ordering::Relaxed) + 1;
        let q = format!(
            "count=10&refresh_index={}&video_type_select=1&aweme_pc_rec_raw_data=%7B%7D&globalwid=&pull_type=0",
            idx
        );
        let val = self.get_json("GET", "/aweme/v1/web/tab/feed/", &q).await?;
        let list = val.get("aweme_list").and_then(|v| v.as_array()).cloned().unwrap_or_default();
        Ok(parse_videos(&list))
    }

    pub async fn picks(&self, tab: i32, reset: bool) -> Result<Vec<DyVideo>, String> {
        let n = {
            let mut cur = self.cursors.write();
            let entry = cur.picks.entry(tab).or_insert(0);
            if reset {
                *entry = 0;
            }
            *entry += 1;
            *entry
        };
        let pull = ((n - 1).min(1)) * 2;
        let mut q = format!(
            "module_id=3003101&count=20&refresh_index={}&refer_type=10&pull_type={}&awemePcRecRawData=%7B%22is_client%22%3Afalse%7D",
            n, pull
        );
        if tab != 0 {
            q.push_str(&format!("&tag_id={}", tab));
        }
        let val = self.get_json("POST", "/aweme/v2/web/module/feed/", &q).await?;
        let list = val.get("aweme_list").and_then(|v| v.as_array()).cloned().unwrap_or_default();
        Ok(parse_videos(&list))
    }

    pub async fn search(&self, keyword: &str, reset: bool) -> Result<Vec<DyVideo>, String> {
        let (offset, search_id) = {
            let mut cur = self.cursors.write();
            if reset {
                cur.search.insert(keyword.to_string(), (0, String::new()));
            }
            cur.search.get(keyword).cloned().unwrap_or((0, String::new()))
        };
        let mut q = format!(
            "search_channel=aweme_video_web&keyword={}&search_source=normal_search&query_correct_type=1&is_filter_search=0&offset={}&count=10",
            url_enc(keyword),
            offset
        );
        if !search_id.is_empty() {
            q.push_str(&format!("&search_id={}", url_enc(&search_id)));
        }
        let val = self.get_json("GET", "/aweme/v1/web/search/item/", &q).await?;
        if val.pointer("/search_nil_info/search_nil_type").and_then(|v| v.as_str()) == Some("verify_check") {
            return Err("抖音搜索触发验证，请稍后再试或先登录".to_string());
        }
        let next_cursor = val.get("cursor").and_then(|v| v.as_i64()).unwrap_or(offset as i64) as i32;
        let new_id = val
            .pointer("/extra/logid")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .to_string();
        let final_id = if search_id.is_empty() { new_id } else { search_id };
        self.cursors
            .write()
            .search
            .insert(keyword.to_string(), (next_cursor, final_id));

        let mut awemes = Vec::new();
        if let Some(data) = val.get("data").and_then(|v| v.as_array()) {
            for item in data {
                if let Some(aw) = item.get("aweme_info") {
                    awemes.push(aw.clone());
                }
            }
        }
        Ok(parse_videos(&awemes))
    }

    pub async fn hot_search(&self) -> Result<Vec<DyHotItem>, String> {
        let val = self
            .get_json("GET", "/aweme/v1/web/hot/search/list/", "detail_list=1&source=6&main_billboard_count=5")
            .await?;
        let mut out = Vec::new();
        if let Some(words) = val.pointer("/data/word_list").and_then(|v| v.as_array()) {
            for w in words {
                let word = w.get("word").and_then(|v| v.as_str()).unwrap_or("").to_string();
                let value = w.get("hot_value").and_then(|v| v.as_f64()).unwrap_or(0.0) as i64;
                if !word.is_empty() {
                    out.push(DyHotItem { word, value });
                }
            }
        }
        Ok(out)
    }

    pub async fn video(&self, id: &str) -> Result<DyVideo, String> {
        let val = self
            .get_json("GET", "/aweme/v1/web/aweme/detail/", &format!("aweme_id={}", url_enc(id)))
            .await?;
        let aw = val
            .get("aweme_detail")
            .cloned()
            .ok_or_else(|| format!("dy: video {} not found", id))?;
        parse_videos(&[aw])
            .into_iter()
            .next()
            .ok_or_else(|| format!("dy: video {} has no playable address", id))
    }

    pub async fn comments(&self, video_id: &str, reset: bool) -> Result<(Vec<DyComment>, bool), String> {
        let cursor = {
            let mut cur = self.cursors.write();
            if reset {
                cur.comments.insert(video_id.to_string(), 0);
            }
            *cur.comments.get(video_id).unwrap_or(&0)
        };
        let q = format!(
            "aweme_id={}&cursor={}&count=20&item_type=0&insert_ids=&whale_cut_token=&cut_version=1&rcFT=",
            url_enc(video_id),
            cursor
        );
        let referer = format!("https://www.douyin.com/video/{}", video_id);
        let val = self
            .get_json_with_referer("GET", "/aweme/v1/web/comment/list/", &q, Some(&referer))
            .await?;
        let next_cursor = val.get("cursor").and_then(|v| v.as_i64()).unwrap_or(cursor as i64) as i32;
        self.cursors.write().comments.insert(video_id.to_string(), next_cursor);

        let list = val.get("comments").and_then(|v| v.as_array()).cloned().unwrap_or_default();
        let items = parse_comments(&list);
        let has_more = val.get("has_more").and_then(|v| v.as_i64()).unwrap_or(0) != 0 && !items.is_empty();
        Ok((items, has_more))
    }

    pub async fn replies(&self, video_id: &str, comment_id: &str, reset: bool) -> Result<(Vec<DyComment>, bool), String> {
        let key = format!("{}:{}", video_id, comment_id);
        let cursor = {
            let mut cur = self.cursors.write();
            if reset {
                cur.replies.insert(key.clone(), 0);
            }
            *cur.replies.get(&key).unwrap_or(&0)
        };
        let q = format!(
            "item_id={}&comment_id={}&cut_version=1&cursor={}&count=20&item_type=0&whale_cut_token=&rcFT=",
            url_enc(video_id),
            url_enc(comment_id),
            cursor
        );
        let referer = format!("https://www.douyin.com/video/{}", video_id);
        let val = self
            .get_json_with_referer("GET", "/aweme/v1/web/comment/list/reply/", &q, Some(&referer))
            .await?;
        let next_cursor = val.get("cursor").and_then(|v| v.as_i64()).unwrap_or(cursor as i64) as i32;
        self.cursors.write().replies.insert(key, next_cursor);

        let list = val
            .get("comments")
            .and_then(|v| v.as_array())
            .or_else(|| val.get("reply_comments").and_then(|v| v.as_array()))
            .cloned()
            .unwrap_or_default();
        let items = parse_comments(&list);
        let has_more = val.get("has_more").and_then(|v| v.as_i64()).unwrap_or(0) != 0 && !items.is_empty();
        Ok((items, has_more))
    }

    pub async fn danmaku(&self, video_id: &str, duration_ms: i64) -> Result<Vec<DyDanmaku>, String> {
        let len = duration_ms.max(30_000);
        let q = format!(
            "app_name=aweme&format=json&group_id={}&item_id={}&start_time=0&end_time={}&duration={}",
            url_enc(video_id),
            url_enc(video_id),
            len,
            len
        );
        let val = self.get_json("GET", "/aweme/v1/web/danmaku/get_v2/", &q).await?;
        let mut out = Vec::new();
        if let Some(list) = val.get("danmaku_list").and_then(|v| v.as_array()) {
            for (idx, d) in list.iter().enumerate() {
                let text = d.get("text").and_then(|v| v.as_str()).unwrap_or("").trim().to_string();
                let at_ms = d.get("offset_time").and_then(|v| v.as_i64()).unwrap_or(0).max(0);
                if !text.is_empty() && at_ms <= len {
                    out.push(DyDanmaku {
                        id: format!("dy-{}-{}", idx, at_ms),
                        at_ms,
                        text,
                        mode: 1,
                    });
                }
            }
        }
        Ok(out)
    }

    pub async fn live_list(&self, reset: bool) -> Result<Vec<DyVideo>, String> {
        if reset {
            self.cursors.write().live_seen.clear();
        }
        let q = "app_name=douyin_web&live_id=1&request_tag_from=web&need_map=1&liveid=1&is_draw=1&inner_from_drawer=0&custom_count=30&action=load_more&action_type=loadmore&enter_source=web_homepage_hot_web_live_card&source_key=web_homepage_hot_web_live_card&maxtime=0";
        let val = self.get_json("GET", "/webcast/feed/", q).await?;
        let mut out = Vec::new();
        let mut seen = self.cursors.write();
        if let Some(data) = val.get("data").and_then(|v| v.as_array()) {
            for d in data {
                let typ = d.get("type").and_then(|v| v.as_i64()).unwrap_or(0);
                let pseudo = d.get("is_pseudo_living").and_then(|v| v.as_bool()).unwrap_or(false);
                if typ != 1 || pseudo {
                    continue;
                }
                if let Some(rm) = d.get("data") {
                    if let Some(v) = parse_live_room(rm, true) {
                        if seen.live_seen.insert(v.id.clone()) {
                            out.push(v);
                        }
                    }
                }
            }
        }
        Ok(out)
    }

    pub async fn live_room(&self, web_rid: &str) -> Result<DyVideo, String> {
        if web_rid.trim().is_empty() {
            return Err("empty web_rid".to_string());
        }
        self.ensure_anonymous_if_needed().await;
        let encoded = format!(
            "aid=6383&app_name=douyin_web&live_id=1&device_platform=web&language=zh-CN&enter_from=web_live&cookie_enabled=true&screen_width=1920&screen_height=1080&browser_language=zh-CN&browser_platform=MacIntel&browser_name=Chrome&browser_version=131.0.0.0&web_rid={}",
            url_enc(web_rid)
        );
        let sig = self.signer.sign(&encoded, "");
        let address = format!(
            "https://live.douyin.com/webcast/room/web/enter/?{}&a_bogus={}",
            encoded,
            url_enc(&sig)
        );
        let cookie = self.login.read().cookie.clone();
        let mut req = self
            .http
            .get(&address)
            .header("User-Agent", DOUYIN_UA)
            .header("Referer", format!("https://live.douyin.com/{}", web_rid));
        if !cookie.is_empty() {
            req = req.header("Cookie", cookie);
        }
        let resp = req.send().await.map_err(|e| e.to_string())?;
        if !resp.status().is_success() {
            return Err(format!("dy live HTTP {}", resp.status()));
        }
        let val: Value = resp.json().await.map_err(|e| e.to_string())?;
        let sc = val.get("status_code").and_then(|v| v.as_i64()).unwrap_or(-1);
        if sc != 0 {
            return Err(format!("dy live status {}", sc));
        }
        let rs = val.pointer("/data/room_status").and_then(|v| v.as_i64()).unwrap_or(-1);
        if rs != 0 {
            return Err("主播已下播".to_string());
        }
        let rm = val
            .pointer("/data/data/0")
            .ok_or_else(|| "missing room data".to_string())?;
        if rm.get("status").and_then(|v| v.as_i64()).unwrap_or(0) != 2 {
            return Err("主播已下播".to_string());
        }
        let mut v = parse_live_room(rm, true).ok_or_else(|| "no playable live stream".to_string())?;
        if let Some(ref mut l) = v.live {
            if l.web_rid.is_empty() {
                l.web_rid = web_rid.to_string();
            }
        }
        Ok(v)
    }

    pub async fn self_profile(&self) -> Result<DyUser, String> {
        let val = self.get_json("GET", "/aweme/v1/web/user/profile/self/", "").await?;
        let u = val.get("user").ok_or_else(|| "需要登录".to_string())?;
        let sec = str_field(u, "sec_uid");
        if sec.is_empty() {
            return Err("需要登录".to_string());
        }
        Ok(parse_user(u))
    }

    pub async fn user_profile(&self, sec_uid: &str) -> Result<DyUser, String> {
        let val = self
            .get_json(
                "GET",
                "/aweme/v1/web/user/profile/other/",
                &format!("sec_user_id={}&publish_video_strategy_type=2", url_enc(sec_uid)),
            )
            .await?;
        let u = val.get("user").ok_or_else(|| "user not found".to_string())?;
        Ok(parse_user(u))
    }

    pub async fn fetch_image(&self, url: &str) -> Result<(Vec<u8>, String), String> {
        let resp = self
            .http
            .get(url)
            .header("User-Agent", DOUYIN_UA)
            .header("Referer", "https://www.douyin.com/")
            .send()
            .await
            .map_err(|e| e.to_string())?;
        if !resp.status().is_success() {
            return Err(format!("dy image HTTP {}", resp.status()));
        }
        let ct = resp
            .headers()
            .get(reqwest::header::CONTENT_TYPE)
            .and_then(|v| v.to_str().ok())
            .unwrap_or("image/jpeg")
            .to_string();
        let bytes = resp.bytes().await.map_err(|e| e.to_string())?;
        Ok((bytes.to_vec(), ct))
    }
}

fn login_from_cookies(cs: &[DyCookie]) -> LoginState {
    let mut parts = Vec::with_capacity(cs.len());
    let mut uifid = String::new();
    let mut ms_token = String::new();
    let mut verify_fp = String::new();
    let mut has_session = false;
    for ck in cs {
        if ck.name.is_empty() {
            continue;
        }
        parts.push(format!("{}={}", ck.name, ck.value));
        match ck.name.as_str() {
            "UIFID" => uifid = ck.value.clone(),
            "msToken" => ms_token = ck.value.clone(),
            "s_v_web_id" => verify_fp = ck.value.clone(),
            "sessionid" | "sessionid_ss" | "sid_tt" | "sid_guard" if !ck.value.is_empty() => has_session = true,
            _ => {}
        }
    }
    LoginState {
        cookie: parts.join("; "),
        guest_cookie: String::new(),
        uifid,
        ms_token,
        verify_fp,
        webid: String::new(),
        has_session,
        bootstrapped: false,
    }
}

/// 合并两段 "k=v; k=v"，后出现的同名键覆盖先出现的
fn cookie_merge(base: &str, extra: &str) -> String {
    let mut list: Vec<(String, String)> = Vec::new();
    for part in base.split(';').chain(extra.split(';')) {
        let part = part.trim();
        if let Some((k, v)) = part.split_once('=') {
            let k = k.trim();
            let v = v.trim().to_string();
            if k.is_empty() {
                continue;
            }
            match list.iter_mut().find(|(ek, _)| ek == k) {
                Some(slot) => slot.1 = v,
                None => list.push((k.to_string(), v)),
            }
        }
    }
    list.iter()
        .map(|(k, v)| format!("{}={}", k, v))
        .collect::<Vec<_>>()
        .join("; ")
}

/// 从网页脚本里找 "key":"value" 或转义形态 \"key\":\"value\"，取出 value
fn extract_json_string(body: &str, key: &str) -> Option<String> {
    let mut from = 0;
    while let Some(pos) = body[from..].find(key) {
        let abs = from + pos;
        // key 前一个字符必须是引号（可带转义），避免命中 msTokenValue 这类
        let head = body[..abs].trim_end_matches('\\');
        if head.ends_with('"') {
            let rest = &body[abs + key.len()..];
            let mut it = rest.char_indices().skip_while(|(_, c)| {
                matches!(c, '\\' | '"' | ':' | ' ' | '\t' | '\n' | '\r')
            });
            // 上面已跳过引号和冒号，但 value 前的引号也被跳过了，直接读到下一个引号
            if let Some((start, _)) = it.next() {
                let seg = &rest[start..];
                let mut out = String::new();
                let mut chars = seg.chars();
                while let Some(c) = chars.next() {
                    match c {
                        '"' => break,
                        '\\' => {
                            if let Some(n) = chars.next() {
                                out.push(n);
                            }
                        }
                        _ => out.push(c),
                    }
                }
                if !out.is_empty() && out != "null" {
                    return Some(out);
                }
            }
        }
        from = abs + key.len();
    }
    None
}

fn str_field(v: &Value, key: &str) -> String {
    v.get(key).and_then(|x| x.as_str()).unwrap_or("").to_string()
}

fn id_field(v: &Value, key: &str) -> String {
    match v.get(key) {
        Some(Value::String(s)) => s.clone(),
        Some(Value::Number(n)) => n.to_string(),
        _ => String::new(),
    }
}

fn first_url(v: &Value) -> String {
    v.get("url_list")
        .and_then(|x| x.as_array())
        .and_then(|a| a.first())
        .and_then(|x| x.as_str())
        .unwrap_or("")
        .to_string()
}

fn parse_user(u: &Value) -> DyUser {
    DyUser {
        id: str_field(u, "sec_uid"),
        uid: str_field(u, "uid"),
        name: str_field(u, "nickname"),
        signature: str_field(u, "signature"),
        avatar: u.get("avatar_larger").map(first_url).filter(|s| !s.is_empty()).unwrap_or_else(|| {
            u.get("avatar_thumb").map(first_url).unwrap_or_default()
        }),
        following: u.get("following_count").and_then(|v| v.as_i64()).unwrap_or(0),
        followers: u.get("follower_count").and_then(|v| v.as_i64()).unwrap_or(0),
        liked: u.get("total_favorited").and_then(|v| v.as_i64()).unwrap_or(0),
        works: u.get("aweme_count").and_then(|v| v.as_i64()).unwrap_or(0),
    }
}

fn parse_videos(list: &[Value]) -> Vec<DyVideo> {
    let mut out = Vec::new();
    for aw in list {
        if let Some(raw_room) = aw.pointer("/cell_room/rawdata").and_then(|v| v.as_str()) {
            if let Ok(rm) = serde_json::from_str::<Value>(raw_room) {
                if let Some(lv) = parse_live_room(&rm, false) {
                    out.push(lv);
                    continue;
                }
            }
        }
        let id = str_field(aw, "aweme_id");
        if id.is_empty() {
            continue;
        }
        let aweme_type = aw.get("aweme_type").and_then(|v| v.as_i64()).unwrap_or(0);
        let desc = str_field(aw, "desc");
        let created_at = aw.get("create_time").and_then(|v| v.as_i64()).unwrap_or(0) * 1000;
        let author_val = aw.get("author").unwrap_or(&Value::Null);
        let author = str_field(author_val, "nickname");
        let author_id = str_field(author_val, "sec_uid");
        let author_uid = str_field(author_val, "uid");
        let avatar = author_val.get("avatar_thumb").map(first_url).unwrap_or_default();

        let stats = aw.get("statistics").unwrap_or(&Value::Null);
        let likes = stats.get("digg_count").and_then(|v| v.as_i64()).unwrap_or(0);
        let comments = stats.get("comment_count").and_then(|v| v.as_i64()).unwrap_or(0);
        let collects = stats.get("collect_count").and_then(|v| v.as_i64()).unwrap_or(0);
        let shares = stats.get("share_count").and_then(|v| v.as_i64()).unwrap_or(0);

        let vid = aw.get("video").unwrap_or(&Value::Null);
        let cover = vid.get("cover").map(first_url).unwrap_or_default();
        let poster = vid.get("origin_cover").map(first_url).unwrap_or_else(|| cover.clone());
        let wide_cover = vid.get("universal_cover_horizontal169_big").map(first_url).unwrap_or_default();
        let duration_ms = vid.get("duration").and_then(|v| v.as_i64()).unwrap_or(0);

        // Check album post
        if let Some(imgs) = aw.get("images").and_then(|v| v.as_array()) {
            if !imgs.is_empty() || aweme_type == 68 || aweme_type == 2 {
                let mut photos = Vec::new();
                for im in imgs {
                    let urls = im.get("url_list").and_then(|v| v.as_array()).cloned().unwrap_or_default();
                    let url = urls.first().and_then(|v| v.as_str()).unwrap_or("").to_string();
                    let fallback = urls.last().and_then(|v| v.as_str()).unwrap_or(&url).to_string();
                    let w = im.get("width").and_then(|v| v.as_i64()).unwrap_or(0) as i32;
                    let h = im.get("height").and_then(|v| v.as_i64()).unwrap_or(0) as i32;
                    let live_url = im
                        .pointer("/video/play_addr/url_list/0")
                        .and_then(|v| v.as_str())
                        .unwrap_or("")
                        .to_string();
                    if !url.is_empty() {
                        photos.push(DyPhoto {
                            url,
                            fallback_url: fallback,
                            width: w,
                            height: h,
                            live_video_url: live_url,
                        });
                    }
                }
                if !photos.is_empty() {
                    let mut music_url = aw
                        .pointer("/music/play_url/url_list/0")
                        .and_then(|v| v.as_str())
                        .unwrap_or("")
                        .to_string();
                    if music_url.is_empty() {
                        let candidate = vid.get("play_addr").map(first_url).unwrap_or_default();
                        if !candidate.contains("images_no_sound_volume_audio_file") {
                            music_url = candidate;
                        }
                    }
                    let music_title = aw
                        .pointer("/music/title")
                        .and_then(|v| v.as_str())
                        .unwrap_or("")
                        .to_string();
                    let first_cover = photos.first().map(|p| p.url.clone()).unwrap_or(cover);
                    out.push(DyVideo {
                        id,
                        desc,
                        author,
                        author_id,
                        author_uid,
                        play_url: String::new(),
                        width: photos.first().map(|p| p.width).unwrap_or(0),
                        height: photos.first().map(|p| p.height).unwrap_or(0),
                        ratio: String::new(),
                        duration_ms,
                        likes,
                        comments,
                        collects,
                        shares,
                        cover: first_cover.clone(),
                        poster: first_cover,
                        wide_cover,
                        avatar,
                        created_at,
                        is_album: true,
                        album: Some(DyAlbum {
                            photos,
                            music_url,
                            music_title,
                        }),
                        is_live: false,
                        live: None,
                        qualities: Vec::new(),
                    });
                    continue;
                }
            }
        }

        let (play_url, width, height, qualities) = pick_play_url(vid);
        if play_url.is_empty() {
            continue;
        }

        out.push(DyVideo {
            id,
            desc,
            author,
            author_id,
            author_uid,
            play_url,
            width,
            height,
            ratio: vid.get("ratio").and_then(|v| v.as_str()).unwrap_or("").to_string(),
            duration_ms,
            likes,
            comments,
            collects,
            shares,
            cover,
            poster,
            wide_cover,
            avatar,
            created_at,
            is_album: false,
            album: None,
            is_live: false,
            live: None,
            qualities,
        });
    }
    out
}

fn find_play_addr(addr: &Value) -> String {
    if let Some(urls) = addr.get("url_list").and_then(|v| v.as_array()) {
        for u in urls {
            if let Some(s) = u.as_str() {
                if s.contains("aweme/v1/play") {
                    return s.to_string();
                }
            }
        }
        if let Some(first) = urls.first().and_then(|v| v.as_str()) {
            return first.to_string();
        }
    }
    String::new()
}

fn pick_play_url(vid: &Value) -> (String, i32, i32, Vec<DyQuality>) {
    let top = vid.get("play_addr").unwrap_or(&Value::Null);
    let mut best_url = String::new();
    let mut best_size = i64::MAX;
    let mut best_w = top.get("width").and_then(|v| v.as_i64()).unwrap_or(0) as i32;
    let mut best_h = top.get("height").and_then(|v| v.as_i64()).unwrap_or(0) as i32;
    let mut qualities = Vec::new();

    if let Some(gears) = vid.get("bit_rate").and_then(|v| v.as_array()) {
        for g in gears {
            let format = str_field(g, "format");
            let name = str_field(g, "gear_name");
            let is_h265 = g.get("is_h265").and_then(|v| v.as_i64()).unwrap_or(0);
            if format == "dash" {
                continue;
            }
            let addr = g.get("play_addr").unwrap_or(&Value::Null);
            let u = find_play_addr(addr);
            if u.is_empty() {
                continue;
            }
            let sz = addr.get("data_size").and_then(|v| v.as_i64()).unwrap_or(0);
            let w = addr.get("width").and_then(|v| v.as_i64()).unwrap_or(0) as i32;
            let h = addr.get("height").and_then(|v| v.as_i64()).unwrap_or(0) as i32;
            let short = w.min(h);
            let q_name = match short {
                2000.. => "4K",
                1400.. => "2K",
                1080.. => "1080P",
                720.. => "720P",
                _ => "540P",
            };
            qualities.push(DyQuality {
                name: q_name.to_string(),
                play_url: u.clone(),
                size: sz,
            });
            if is_h265 == 0 && !name.starts_with("adapt") && sz > 0 && sz < best_size {
                best_size = sz;
                best_url = u;
                best_w = w;
                best_h = h;
            }
        }
    }

    if best_url.is_empty() {
        best_url = find_play_addr(top);
    }
    (best_url, best_w, best_h, qualities)
}

fn https_url(u: &str) -> String {
    if let Some(rest) = u.strip_prefix("http://") {
        format!("https://{}", rest)
    } else {
        u.to_string()
    }
}

fn live_key_rank(key: &str) -> i32 {
    match key.to_ascii_lowercase().as_str() {
        "origin" | "origion" => 6,
        "uhd" | "full_hd1" => 5,
        "hd" | "hd1" => 4,
        "sd" | "sd2" => 3,
        "ld" | "sd1" => 2,
        "md" => 1,
        _ => 0,
    }
}

fn live_sdk_name(key: &str) -> &'static str {
    match key.to_ascii_lowercase().as_str() {
        "origin" | "origion" => "原画",
        "uhd" | "full_hd1" => "蓝光",
        "hd" | "hd1" => "超清",
        "sd" | "sd2" => "高清",
        "ld" | "sd1" => "标清",
        "md" => "流畅",
        _ => "",
    }
}

fn live_map_name(key: &str, res_names: Option<&Value>) -> String {
    if let Some(n) = res_names
        .and_then(|m| m.get(key))
        .and_then(|v| v.as_str())
        .filter(|s| !s.is_empty())
    {
        return n.to_string();
    }
    let mapped = live_sdk_name(key);
    if mapped.is_empty() {
        key.to_string()
    } else {
        mapped.to_string()
    }
}

fn sdk_params_h264(params_json: &str) -> bool {
    serde_json::from_str::<Value>(params_json)
        .ok()
        .and_then(|v| {
            v.get("VCodec")
                .or_else(|| v.get("vcodec"))
                .and_then(|x| x.as_str())
                .map(|s| s.eq_ignore_ascii_case("h264"))
        })
        .unwrap_or(false)
}

#[derive(Clone)]
struct ParsedLiveVariant {
    name: String,
    sdk_key: String,
    hls: String,
    h264: bool,
    level: i32,
}

fn parse_live_room(rm: &Value, on_air: bool) -> Option<DyVideo> {
    let status = rm.get("status").and_then(|v| v.as_i64()).unwrap_or(0);
    if !on_air && status != 2 {
        return None;
    }
    let mut id = id_field(rm, "id_str");
    if id.is_empty() {
        id = id_field(rm, "id");
    }
    let title = str_field(rm, "title");
    let cover = rm.get("cover").map(first_url).unwrap_or_default();
    let owner = rm.get("owner").unwrap_or(&Value::Null);
    let author = str_field(owner, "nickname");
    let author_id = str_field(owner, "sec_uid");
    let mut web_rid = id_field(owner, "web_rid");
    if web_rid.is_empty() {
        web_rid = id_field(rm, "web_rid");
    }
    let avatar = owner.get("avatar_thumb").map(first_url).unwrap_or_default();
    let viewers = rm
        .pointer("/stats/user_count_str")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();

    let stream = rm.get("stream_url").unwrap_or(&Value::Null);
    let res_names = stream.get("resolution_name");
    let sdk_data_raw = stream
        .pointer("/live_core_sdk_data/pull_data/stream_data")
        .and_then(|v| v.as_str())
        .unwrap_or("");
    let sdk_data_val: Option<Value> = if sdk_data_raw.is_empty() {
        None
    } else {
        serde_json::from_str::<Value>(sdk_data_raw).ok()
    };
    let sdk_map = sdk_data_val
        .as_ref()
        .and_then(|v| v.get("data"))
        .and_then(|v| v.as_object());

    let mut variants: Vec<ParsedLiveVariant> = Vec::new();
    fn build_sdk_variant(name: String, key: &str, level: i32, entry: &Value) -> Option<ParsedLiveVariant> {
        let main = entry.get("main").unwrap_or(&Value::Null);
        let backup = entry.get("backup").unwrap_or(&Value::Null);
        let main_hls = https_url(&str_field(main, "hls"));
        let backup_hls = https_url(&str_field(backup, "hls"));
        let main_h264 = sdk_params_h264(&str_field(main, "sdk_params"));
        let backup_h264 = sdk_params_h264(&str_field(backup, "sdk_params"));
        let (chosen_hls, is_h264) = if !main_hls.is_empty() && (main_h264 || backup_hls.is_empty() || !backup_h264) {
            (main_hls, main_h264)
        } else if !backup_hls.is_empty() {
            (backup_hls, backup_h264)
        } else {
            return None;
        };
        Some(ParsedLiveVariant {
            name,
            sdk_key: key.to_string(),
            hls: chosen_hls,
            h264: is_h264,
            level,
        })
    }

    if let (Some(q_arr), Some(data_map)) = (
        stream
            .pointer("/live_core_sdk_data/pull_data/options/qualities")
            .and_then(|v| v.as_array()),
        sdk_map,
    ) {
        for q in q_arr {
            let sdk_key = str_field(q, "sdk_key");
            if sdk_key.is_empty() || sdk_key.eq_ignore_ascii_case("ao") {
                continue;
            }
            if let Some(entry) = data_map.get(&sdk_key) {
                let raw_name = str_field(q, "name");
                let name = if raw_name.is_empty() {
                    live_map_name(&sdk_key, res_names)
                } else {
                    raw_name
                };
                let level = q.get("level").and_then(|v| v.as_i64()).unwrap_or(0) as i32;
                if let Some(v) = build_sdk_variant(name, &sdk_key, level, entry) {
                    variants.push(v);
                }
            }
        }
    }

    if variants.is_empty() {
        if let Some(data_map) = sdk_map {
            for (sdk_key, entry) in data_map {
                if sdk_key.eq_ignore_ascii_case("ao") {
                    continue;
                }
                let name = live_map_name(sdk_key, res_names);
                if let Some(v) = build_sdk_variant(name, sdk_key, live_key_rank(sdk_key), entry) {
                    variants.push(v);
                }
            }
        }
    }

    if variants.is_empty() {
        if let Some(hls_map) = stream.get("hls_pull_url_map").and_then(|v| v.as_object()) {
            for (sdk_key, val) in hls_map {
                if sdk_key.eq_ignore_ascii_case("ao") {
                    continue;
                }
                let u = https_url(val.as_str().unwrap_or(""));
                if u.is_empty() {
                    continue;
                }
                variants.push(ParsedLiveVariant {
                    name: live_map_name(sdk_key, res_names),
                    sdk_key: sdk_key.clone(),
                    hls: u,
                    h264: false,
                    level: live_key_rank(sdk_key),
                });
            }
        }
    }

    variants.sort_by(|a, b| {
        b.level
            .cmp(&a.level)
            .then_with(|| live_key_rank(&b.sdk_key).cmp(&live_key_rank(&a.sdk_key)))
            .then_with(|| a.name.cmp(&b.name))
    });

    let mut dedup: Vec<ParsedLiveVariant> = Vec::with_capacity(variants.len());
    let mut seen_names: HashMap<String, usize> = HashMap::new();
    for v in variants {
        if let Some(&idx) = seen_names.get(&v.name) {
            if !dedup[idx].h264 && v.h264 {
                dedup[idx] = v;
            }
            continue;
        }
        seen_names.insert(v.name.clone(), dedup.len());
        dedup.push(v);
    }

    let def_name = stream
        .pointer("/live_core_sdk_data/pull_data/options/default_quality/name")
        .and_then(|v| v.as_str())
        .unwrap_or("");
    let def_sdk_key = stream
        .pointer("/live_core_sdk_data/pull_data/options/default_quality/sdk_key")
        .and_then(|v| v.as_str())
        .unwrap_or("");

    let mut default_quality = String::new();
    let mut default_hls = String::new();
    if !def_name.is_empty() || !def_sdk_key.is_empty() {
        for st in &dedup {
            if (!def_name.is_empty() && st.name == def_name)
                || (!def_sdk_key.is_empty() && st.sdk_key == def_sdk_key)
            {
                default_quality = st.name.clone();
                default_hls = st.hls.clone();
                break;
            }
        }
        if default_quality.is_empty() {
            default_quality = def_name.to_string();
        }
    }

    let h264_default_hls = dedup
        .iter()
        .find(|st| {
            st.h264
                && ((!def_name.is_empty() && st.name == def_name)
                    || (!def_sdk_key.is_empty() && st.sdk_key == def_sdk_key))
        })
        .map(|st| st.hls.clone())
        .unwrap_or_default();
    let h264_best_hls = dedup
        .iter()
        .find(|st| st.h264)
        .map(|st| st.hls.clone())
        .unwrap_or_default();

    let map_fallback = stream
        .get("hls_pull_url_map")
        .and_then(|m| m.as_object())
        .and_then(|m| {
            ["HD1", "SD2", "FULL_HD1", "ORIGION", "ORIGIN", "SD1"]
                .iter()
                .find_map(|k| m.get(*k).and_then(|x| x.as_str()).filter(|s| !s.is_empty()))
        })
        .map(https_url)
        .unwrap_or_default();
    let raw_hls = https_url(
        stream
            .get("hls_pull_url")
            .and_then(|v| v.as_str())
            .unwrap_or(""),
    );

    let chosen_hls = if !h264_default_hls.is_empty() {
        h264_default_hls
    } else if !h264_best_hls.is_empty() {
        h264_best_hls
    } else if !default_hls.is_empty() {
        default_hls
    } else if !map_fallback.is_empty() {
        map_fallback
    } else if !raw_hls.is_empty() {
        raw_hls
    } else {
        dedup.first().map(|st| st.hls.clone()).unwrap_or_default()
    };

    if chosen_hls.is_empty() {
        return None;
    }

    if default_quality.is_empty() {
        default_quality = dedup
            .iter()
            .find(|st| st.hls == chosen_hls)
            .map(|st| st.name.clone())
            .unwrap_or_else(|| "原画".to_string());
    }

    let qualities: Vec<DyQuality> = dedup
        .into_iter()
        .map(|st| DyQuality {
            name: st.name,
            play_url: st.hls,
            size: 0,
        })
        .collect();

    Some(DyVideo {
        id: format!("live:{}", id),
        desc: title,
        author,
        author_id,
        author_uid: String::new(),
        play_url: chosen_hls.clone(),
        width: 0,
        height: 0,
        ratio: String::new(),
        duration_ms: 0,
        likes: 0,
        comments: 0,
        collects: 0,
        shares: 0,
        cover: cover.clone(),
        poster: cover,
        wide_cover: String::new(),
        avatar,
        created_at: 0,
        is_album: false,
        album: None,
        is_live: true,
        live: Some(DyLiveInfo {
            room_id: id,
            web_rid,
            hls: chosen_hls,
            default_quality,
            viewers,
        }),
        qualities,
    })
}

fn parse_comments(list: &[Value]) -> Vec<DyComment> {
    let mut out = Vec::with_capacity(list.len());
    for c in list {
        let user = c.get("user").unwrap_or(&Value::Null);
        let mut pics = Vec::new();
        if let Some(arr) = c.get("image_list").and_then(|v| v.as_array()) {
            for im in arr {
                let u = im
                    .get("origin_url")
                    .map(first_url)
                    .filter(|s| !s.is_empty())
                    .unwrap_or_else(|| im.get("medium_url").map(first_url).unwrap_or_default());
                if !u.is_empty() {
                    pics.push(u);
                }
            }
        }
        out.push(DyComment {
            id: id_field(c, "cid"),
            author: str_field(user, "nickname"),
            author_id: str_field(user, "sec_uid"),
            avatar: user.get("avatar_thumb").map(first_url).unwrap_or_default(),
            text: str_field(c, "text"),
            place: str_field(c, "ip_label"),
            reply_to: str_field(c, "reply_to_username"),
            likes: c.get("digg_count").and_then(|v| v.as_i64()).unwrap_or(0),
            replies: c.get("reply_comment_total").and_then(|v| v.as_i64()).unwrap_or(0),
            created_at: c.get("create_time").and_then(|v| v.as_i64()).unwrap_or(0) * 1000,
            pics,
        });
    }
    out
}

fn rand_str(n: usize, set: &[u8]) -> String {
    let mut rng = rand::thread_rng();
    let mut out = Vec::with_capacity(n);
    for _ in 0..n {
        out.push(set[rng.gen_range(0..set.len())]);
    }
    String::from_utf8(out).unwrap_or_default()
}

fn to_base36(mut n: u64) -> String {
    if n == 0 {
        return "0".to_string();
    }
    let chars = b"0123456789abcdefghijklmnopqrstuvwxyz";
    let mut out = Vec::new();
    while n > 0 {
        out.push(chars[(n % 36) as usize]);
        n /= 36;
    }
    out.reverse();
    String::from_utf8(out).unwrap_or_default()
}

fn url_enc(s: &str) -> String {
    form_urlencoded::byte_serialize(s.as_bytes()).collect()
}

#[cfg(test)]
mod live_tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn live_room_parses_feed_status_zero_when_on_air() {
        let rm = json!({
            "id_str": "73500112233",
            "status": 0,
            "title": "测试直播间",
            "cover": { "url_list": ["https://p3.douyinpic.com/cover.jpg"] },
            "owner": {
                "nickname": "主播A",
                "sec_uid": "sec-123",
                "web_rid": "889900",
                "avatar_thumb": { "url_list": ["https://p3.douyinpic.com/avatar.jpg"] }
            },
            "stats": { "user_count_str": "1.2万" },
            "stream_url": {
                "hls_pull_url_map": {
                    "HD1": "http://pull-hls.douyincdn.com/live/stream_hd.m3u8"
                }
            }
        });
        assert!(parse_live_room(&rm, false).is_none());
        let parsed = parse_live_room(&rm, true).expect("on_air room with status 0 should parse");
        assert_eq!(parsed.id, "live:73500112233");
        assert!(parsed.is_live);
        let live = parsed.live.expect("live info");
        assert_eq!(live.web_rid, "889900");
        assert_eq!(live.hls, "https://pull-hls.douyincdn.com/live/stream_hd.m3u8");
    }

    #[test]
    fn live_room_prefers_h264_over_hevc_and_skips_audio_only() {
        let sdk_data = serde_json::json!({
            "data": {
                "origin": {
                    "main": {
                        "hls": "http://cdn.example.com/origin_h265.m3u8",
                        "sdk_params": r#"{"VCodec":"h265"}"#
                    },
                    "backup": {
                        "hls": "http://cdn.example.com/origin_h264_bak.m3u8",
                        "sdk_params": r#"{"VCodec":"h264"}"#
                    }
                },
                "hd": {
                    "main": {
                        "hls": "http://cdn.example.com/hd_h264.m3u8",
                        "sdk_params": r#"{"VCodec":"h264"}"#
                    }
                },
                "ao": {
                    "main": {
                        "hls": "http://cdn.example.com/audio_only.m3u8",
                        "sdk_params": r#"{"VCodec":"h264"}"#
                    }
                }
            }
        })
        .to_string();

        let rm = json!({
            "id_str": "73500999",
            "status": 2,
            "title": "SDK流测试",
            "owner": { "nickname": "主播B", "sec_uid": "sec-b", "web_rid": "112233" },
            "stream_url": {
                "live_core_sdk_data": {
                    "pull_data": {
                        "options": {
                            "default_quality": { "name": "原画", "sdk_key": "origin" },
                            "qualities": [
                                { "name": "原画", "sdk_key": "origin", "level": 6 },
                                { "name": "超清", "sdk_key": "hd", "level": 4 },
                                { "name": "仅听", "sdk_key": "ao", "level": 0 }
                            ]
                        },
                        "stream_data": sdk_data
                    }
                }
            }
        });
        let parsed = parse_live_room(&rm, true).expect("sdk stream room");
        let live = parsed.live.expect("live");
        assert_eq!(live.hls, "https://cdn.example.com/origin_h264_bak.m3u8");
        assert_eq!(parsed.qualities.len(), 2);
        assert!(parsed.qualities.iter().all(|q| q.name != "仅听"));
    }
}
