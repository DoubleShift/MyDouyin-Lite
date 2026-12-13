package dev.atomcode.mydouyinlite.data.model

import kotlinx.serialization.Serializable

@Serializable
data class ApiErrorResponse(
    val error: String = ""
)

@Serializable
data class StreamPlayResponse(
    val routeId: String = "",
    val proxyUrl: String = ""
)

@Serializable
data class DyVideo(
    val id: String = "",
    val desc: String = "",
    val author: String = "",
    val authorId: String = "",
    val authorUid: String = "",
    val playUrl: String = "",
    val width: Int = 0,
    val height: Int = 0,
    /** 画面比例标记，如 1080p / 720p / 1280 */
    val ratio: String = "",
    val durationMs: Long = 0,
    val likes: Long = 0,
    val comments: Long = 0,
    val collects: Long = 0,
    val shares: Long = 0,
    val cover: String = "",
    val poster: String = "",
    val wideCover: String = "",
    val avatar: String = "",
    val createdAt: Long = 0,
    val isAlbum: Boolean = false,
    val isLive: Boolean = false
)

@Serializable
data class DyTab(
    val id: Int = 0,
    val name: String = ""
)

@Serializable
data class DyVideoListResponse(
    val items: List<DyVideo> = emptyList(),
    val tabs: List<DyTab> = emptyList()
)

@Serializable
data class DyHotItem(
    val word: String = "",
    val value: Long = 0
)

@Serializable
data class DyComment(
    val id: String = "",
    val author: String = "",
    val authorId: String = "",
    val avatar: String = "",
    val text: String = "",
    val place: String = "",
    val replyTo: String = "",
    val likes: Long = 0,
    val replies: Long = 0,
    val createdAt: Long = 0,
    val pics: List<String> = emptyList()
)

@Serializable
data class DyCommentListResponse(
    val items: List<DyComment> = emptyList(),
    val hasMore: Boolean = false,
    val guestLimited: Boolean = false
)

@Serializable
data class DyHotResponse(
    val items: List<DyHotItem> = emptyList()
)

@Serializable
data class DyUser(
    val id: String = "",
    val uid: String = "",
    val name: String = "",
    val signature: String = "",
    val avatar: String = "",
    val following: Long = 0,
    val followers: Long = 0,
    val liked: Long = 0,
    val works: Long = 0
)

@Serializable
data class DySelfResponse(
    val loggedIn: Boolean = false,
    val user: DyUser? = null,
    val error: String? = null
)

@Serializable
data class DyQrStart(
    val qrcode: String = "",
    val token: String = ""
)

/** status：1 待扫码，2 已扫待确认，3 已确认，其它为过期或失败 */
@Serializable
data class DyQrStatus(
    val status: Int = 0,
    val loggedIn: Boolean = false
)