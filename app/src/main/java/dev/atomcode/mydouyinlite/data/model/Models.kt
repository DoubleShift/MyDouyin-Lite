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