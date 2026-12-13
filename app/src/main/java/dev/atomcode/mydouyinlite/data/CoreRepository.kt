package dev.atomcode.mydouyinlite.data

import dev.atomcode.mydouyinlite.core.CoreManager
import dev.atomcode.mydouyinlite.core.CoreState
import dev.atomcode.mydouyinlite.data.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

class CoreRepository {
    val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private fun ready(): CoreState.Ready {
        return when (val s = CoreManager.state.value) {
            is CoreState.Ready -> s
            is CoreState.Error -> throw IllegalStateException(s.message)
            is CoreState.Initializing -> throw IllegalStateException("核心仍在启动")
        }
    }

    private fun enc(v: String): String = URLEncoder.encode(v, StandardCharsets.UTF_8.name())

    private suspend inline fun <reified T> get(path: String): T = withContext(Dispatchers.IO) {
        val r = ready()
        val req = Request.Builder()
            .url("${r.baseUrl}$path")
            .header("X-Core-Token", r.token)
            .get()
            .build()
        execute(req)
    }

    private suspend inline fun <reified T> post(path: String, bodyJson: String): T = withContext(Dispatchers.IO) {
        val r = ready()
        val req = Request.Builder()
            .url("${r.baseUrl}$path")
            .header("X-Core-Token", r.token)
            .post(bodyJson.toRequestBody(jsonMediaType))
            .build()
        execute(req)
    }

    private inline fun <reified T> execute(req: Request): T {
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val errMsg = runCatching {
                    json.decodeFromString<ApiErrorResponse>(raw).error
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: "HTTP ${resp.code}"
                throw IllegalStateException(errMsg)
            }
            return json.decodeFromString<T>(raw)
        }
    }

    suspend fun releaseStream(routeId: String) {
        if (routeId.isBlank()) return
        runCatching { post<Map<String, Boolean>>("/api/stream/release", """{"routeId":${json.encodeToString(routeId)}}""") }
    }

    // --- 抖音核心接口 ---
    suspend fun dyFeed(): List<DyVideo> = get<DyVideoListResponse>("/api/dy/feed").items

    suspend fun dyPicks(tab: Int = 0, reset: Boolean = false): DyVideoListResponse =
        get("/api/dy/picks?tab=$tab&reset=${if (reset) 1 else 0}")

    suspend fun dySearch(q: String, reset: Boolean = false): List<DyVideo> =
        get<DyVideoListResponse>("/api/dy/search?q=${enc(q)}&reset=${if (reset) 1 else 0}").items

    suspend fun dyHot(): List<DyHotItem> = get<DyHotResponse>("/api/dy/hot").items

    suspend fun dyComments(id: String, reset: Boolean = false): DyCommentListResponse =
        get("/api/dy/comments?id=${enc(id)}&reset=${if (reset) 1 else 0}")

    suspend fun dyReplies(id: String, cid: String, reset: Boolean = false): DyCommentListResponse =
        get("/api/dy/replies?id=${enc(id)}&cid=${enc(cid)}&reset=${if (reset) 1 else 0}")

    // --- 登录 ---
    suspend fun dySelf(): DySelfResponse = get("/api/dy/self")

    /** 把 WebView 里拿到的整串 Cookie 交给核心保存 */
    suspend fun dySaveCookies(cookieString: String): DySelfResponse =
        post("/api/dy/cookies", """{"cookieString":${json.encodeToString(cookieString)}}""")

    suspend fun dyQrStart(): DyQrStart = get("/api/dy/qr/start")

    suspend fun dyQrPoll(token: String): DyQrStatus =
        get("/api/dy/qr/poll?token=${enc(token)}")

    suspend fun dyLogout() {
        runCatching { post<Map<String, Boolean>>("/api/dy/logout", "{}") }
    }

    suspend fun dyPlay(url: String): StreamPlayResponse =
        post("/api/dy/play", """{"url":${json.encodeToString(url)}}""")
}