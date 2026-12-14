package dev.atomcode.mydouyinlite.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.annotation.OptIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import dev.atomcode.mydouyinlite.core.CoreManager
import dev.atomcode.mydouyinlite.data.CoreRepository
import dev.atomcode.mydouyinlite.data.HistoryStore
import dev.atomcode.mydouyinlite.data.HistoryItem
import dev.atomcode.mydouyinlite.data.model.DyComment
import dev.atomcode.mydouyinlite.data.model.DyVideo
import dev.atomcode.mydouyinlite.ui.theme.DAccent
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 竖滑播放页（设计稿 · 详细页）：
 * 上下滑切换视频（HorizontalPager 竖排），右侧互动栏，底部作者/描述，
 * 顶部返回 / 标题 / 更多。视频经核心代理起播（带 Referer）。
 * 手势：左侧上下滑调亮度，右侧上下滑调音量，左右滑快进/快退，单击暂停。
 */
@Composable
fun PlayerScreen(
    playlist: List<DyVideo>,
    startIndex: Int,
    sourceLabel: String,
    repo: CoreRepository,
    historyStore: HistoryStore,
    onClose: () -> Unit
) {
    val pagerState = rememberPagerState(initialPage = startIndex.coerceIn(0, (playlist.size - 1).coerceAtLeast(0))) { playlist.size }
    var commentsVideo by remember { mutableStateOf<DyVideo?>(null) }

    BackHandler(enabled = commentsVideo == null, onBack = onClose)

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(
            state = pagerState,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            PlayerPage(
                video = playlist[page],
                isActive = pagerState.currentPage == page && commentsVideo == null,
                sourceLabel = sourceLabel,
                repo = repo,
                historyStore = historyStore,
                onOpenComments = { commentsVideo = playlist[page] }
            )
        }

        // 顶部：返回 / 标题 / 更多（设计稿 dp-top）
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 16.dp).align(Alignment.TopStart)
                .padding(top = 24.dp)
        ) {
            GlassCircle(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.weight(1f))
            Text(
                sourceLabel,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xEBFFFFFF),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(140.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(Modifier.weight(1f))
            GlassCircle(onClick = { }) {
                Icon(Icons.Default.MoreHoriz, contentDescription = "更多", tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }

    commentsVideo?.let { v ->
        CommentsSheet(video = v, repo = repo, onDismiss = { commentsVideo = null })
    }
}

private class GestureHud(val text: String, val progress: Float)

@OptIn(UnstableApi::class)
@Composable
internal fun PlayerPage(
    video: DyVideo,
    isActive: Boolean,
    sourceLabel: String,
    repo: CoreRepository,
    historyStore: HistoryStore,
    onOpenComments: () -> Unit,
    // 刷视频流用：isNext 时提前起播缓冲下一条；播完回调 onEnded 让外层翻页
    isNext: Boolean = false,
    onEnded: (() -> Unit)? = null,
    // 竖向翻页的刷视频流里，竖滑要留给翻页，关掉亮度/音量手势
    verticalGestures: Boolean = true
) {
    val context = LocalContext.current
    var proxyUrl by remember(video.id) { mutableStateOf<String?>(null) }
    var routeId by remember(video.id) { mutableStateOf("") }
    var error by remember(video.id) { mutableStateOf<String?>(null) }
    var isPlaying by remember(video.id) { mutableStateOf(true) }
    var showCenterPlay by remember(video.id) { mutableStateOf(false) }
    var player by remember(video.id) { mutableStateOf<ExoPlayer?>(null) }
    var hud by remember(video.id) { mutableStateOf<GestureHud?>(null) }

    // 双击点赞（本地状态，不提交到抖音）
    val tapScope = rememberCoroutineScope()
    var tapJob by remember(video.id) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var lastTapAt by remember(video.id) { mutableStateOf(0L) }
    var liked by remember(video.id) { mutableStateOf(false) }
    var burst by remember(video.id) { mutableStateOf(0) }
    var heartOn by remember(video.id) { mutableStateOf(false) }
    val heartScale = remember(video.id) { Animatable(0.6f) }

    // 进度
    var progPos by remember(video.id) { mutableStateOf(0L) }
    var progDur by remember(video.id) { mutableStateOf(0L) }

    fun togglePlay() {
        isPlaying = !isPlaying
        showCenterPlay = !isPlaying
    }

    fun handleTap() {
        val now = System.currentTimeMillis()
        if (now - lastTapAt < 280) {
            // 双击：点赞并冒爱心
            tapJob?.cancel()
            lastTapAt = 0
            liked = !liked
            if (liked) burst++
        } else {
            // 单击：稍等一下确认不是双击，再暂停/继续
            lastTapAt = now
            tapJob?.cancel()
            tapJob = tapScope.launch {
                kotlinx.coroutines.delay(280)
                togglePlay()
            }
        }
    }

    LaunchedEffect(burst) {
        if (burst > 0) {
            heartOn = true
            heartScale.snapTo(0.6f)
            heartScale.animateTo(1.3f, tween(220))
            kotlinx.coroutines.delay(260)
            heartScale.animateTo(1.7f, tween(180))
            heartOn = false
        }
    }

    // 播放进度，每半秒刷一次
    LaunchedEffect(isActive, player) {
        while (isActive && player != null) {
            val d = player?.duration ?: 0L
            if (d > 0) {
                progPos = (player?.currentPosition ?: 0L).coerceIn(0L, d)
                progDur = d
            }
            kotlinx.coroutines.delay(500)
        }
    }

    // 窗口亮度（仅本窗口生效，退出播放页恢复跟随系统）
    val activity = remember(context) { context.findActivity() }
    DisposableEffect(activity) {
        onDispose { activity?.window?.let { it.attributes = it.attributes.apply { screenBrightness = -1f } } }
    }
    val audioManager = remember(context) { context.getSystemService(AudioManager::class.java) }

    // 起播：经核心注册代理路由（带抖音 Referer）。当前页或下一页都提前准备
    LaunchedEffect(isActive, isNext, video.id) {
        if ((isActive || isNext) && proxyUrl == null && video.playUrl.isNotBlank()) {
            error = null
            runCatching { repo.dyPlay(video.playUrl) }
                .onSuccess { res ->
                    routeId = res.routeId
                    proxyUrl = res.proxyUrl
                }
                .onFailure { error = it.message ?: "起播失败" }
        }
    }

    // 真正看到这一条时才记入观看历史
    LaunchedEffect(isActive, proxyUrl) {
        if (isActive && proxyUrl != null) {
            historyStore.add(
                HistoryItem(
                    id = video.id,
                    title = video.desc,
                    author = video.author,
                    cover = video.cover.ifBlank { video.poster },
                    durMs = video.durationMs,
                    at = System.currentTimeMillis()
                )
            )
        }
    }

    // 离开页面释放代理路由
    val disposeScope = rememberCoroutineScope()
    DisposableEffect(video.id) {
        onDispose {
            val rid = routeId
            if (rid.isNotBlank()) {
                disposeScope.launch { repo.releaseStream(rid) }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 视频区
        if (proxyUrl != null) {
            ExoPlayerSurface(
                url = proxyUrl!!,
                isActive = isActive,
                isPlayingRequested = isPlaying,
                onError = { error = it },
                onPlayerReady = { player = it },
                onEnded = { if (onEnded != null) onEnded.invoke() }
            )
        } else if (error != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Text(error ?: "加载失败", fontSize = 13.sp, color = Color(0x8AFFFFFF))
                Text(
                    "重试",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = DAccent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0x33FF2D55))
                        .clickable { proxyUrl = null }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }

        // 手势层：盖住视频区，位于互动栏/底栏之下
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(video.id, activity, verticalGestures) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startX = down.position.x
                        val startY = down.position.y
                        val w = size.width.toFloat()
                        val h = size.height.toFloat()
                        val slop = 12.dp.toPx()
                        var mode = 0 // 0 未判定 / 1 左侧竖滑(亮度) / 2 右侧竖滑(音量) / 3 横滑(快进)
                        var base = 0f
                        var startPos = 0L
                        var seekTarget = 0L
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            val dx = change.position.x - startX
                            val dy = change.position.y - startY
                            if (!change.pressed) {
                                if (mode == 3) player?.seekTo(seekTarget)
                                else if (mode == 0) handleTap()
                                hud = null
                                break
                            }
                            if (mode == 0) {
                                if (abs(dx) < slop && abs(dy) < slop) continue
                                mode = if (abs(dx) > abs(dy)) 3 else if (startX < w * 0.4f) 1 else 2
                                // 竖滑归翻页器管：不消费、直接退出，让外层翻到下一条
                                if (!verticalGestures && mode != 3) break
                                when (mode) {
                                    1 -> base = activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0f }
                                        ?: (systemBrightness(context) / 255f)
                                    2 -> base = (audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0).toFloat()
                                    3 -> {
                                        startPos = player?.currentPosition ?: 0L
                                        seekTarget = startPos
                                    }
                                }
                            }
                            change.consume()
                            when (mode) {
                                1 -> {
                                    // 上滑变亮
                                    val v = (base - dy / h * 1.5f).coerceIn(0f, 1f)
                                    activity?.window?.let { it.attributes = it.attributes.apply { screenBrightness = v } }
                                    hud = GestureHud("亮度 ${(v * 100).roundToInt()}%", v)
                                }
                                2 -> {
                                    val max = (audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15).coerceAtLeast(1)
                                    val v = (base - dy / h * 1.5f * max).roundToInt().coerceIn(0, max)
                                    audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
                                    hud = GestureHud("音量 ${(v * 100 / max)}%", v.toFloat() / max)
                                }
                                else -> {
                                    val dur = player?.duration?.takeIf { it > 0 } ?: 0L
                                    seekTarget = (startPos + (dx / w * 90_000f).toLong()).coerceIn(0L, dur)
                                    val delta = ((seekTarget - startPos) / 1000f).roundToInt()
                                    hud = GestureHud(
                                        (if (delta >= 0) "快进 " else "快退 ") + abs(delta) + " 秒\n${fmtMs(seekTarget)} / ${fmtMs(dur)}",
                                        if (dur > 0) seekTarget.toFloat() / dur else 0f
                                    )
                                }
                            }
                        }
                    }
                }
        )

        // 手势提示浮层
        hud?.let { h ->
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(width = 132.dp, height = 72.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0x99000000))
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(h.text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Box(
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .width(88.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color(0x33FFFFFF))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(h.progress.coerceIn(0f, 1f))
                                .height(3.dp)
                                .background(Color.White)
                        )
                    }
                }
            }
        }

        // 双击点赞的爱心
        if (heartOn) {
            Text(
                "\u2764",
                fontSize = 76.sp,
                color = Color(0xE6FF2D55),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(bottom = 80.dp)
                    .graphicsLayer {
                        scaleX = heartScale.value
                        scaleY = heartScale.value
                        alpha = if (heartScale.value > 1.3f) (1f - (heartScale.value - 1.3f) / 0.4f).coerceIn(0f, 1f) else 1f
                    }
            )
        }

        // 暂停时中央播放键（设计稿 dp-center）
        if (!isPlaying && proxyUrl != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.align(Alignment.Center).size(64.dp).clip(CircleShape).background(Color(0x24FFFFFF))
                    .clickable {
                        isPlaying = true
                        showCenterPlay = false
                    }
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = "播放", tint = Color.White, modifier = Modifier.size(28.dp))
            }
        }

        // 右侧互动栏（设计稿 dp-rail：点赞/评论/收藏/分享）
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp, bottom = 200.dp)
        ) {
            RailItem(
                if (liked) "\u2764" else "\u2665",
                formatCount(video.likes + if (liked) 1 else 0),
                if (liked) Color(0xFFFF2D55) else Color(0xFFFF4D6A),
                onClick = {
                    liked = !liked
                    if (liked) burst++
                }
            )
            RailItem("\uD83D\uDCAC", formatCount(video.comments), Color.White, onClick = onOpenComments)
            RailItem("\u2605", formatCount(video.collects), Color.White)
            RailItem("\u2197", "分享", Color.White)
        }

        // 底部：作者 + 描述（设计稿 dp-bottom）
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(listOf(Color.Transparent, Color(0xE0000000)))
                )
                .padding(start = 16.dp, end = 16.dp, top = 52.dp, bottom = 18.dp)
        ) {
            // 进度条 + 时间
            val frac = if (progDur > 0) (progPos.toFloat() / progDur).coerceIn(0f, 1f) else 0f
            Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(Color(0x33FFFFFF))) {
                Box(modifier = Modifier.fillMaxWidth(frac).height(2.dp).background(Color.White))
            }
            Text(
                if (progDur > 0) "${fmtMs(progPos)} / ${fmtMs(progDur)}" else "",
                fontSize = 10.sp,
                color = Color(0x99FFFFFF),
                modifier = Modifier.align(Alignment.End).padding(top = 4.dp)
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF1E2430))
                        .then(Modifier.padding(1.5.dp).clip(CircleShape).background(Color.Transparent))
                ) {
                    Text("\uD83C\uDFAC", fontSize = 15.sp)
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "@${video.author}",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "+ 关注",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(DAccent)
                        .padding(horizontal = 14.dp, vertical = 5.dp)
                )
            }
            if (video.desc.isNotBlank()) {
                Text(
                    video.desc,
                    fontSize = 13.sp,
                    color = Color(0xD1FFFFFF),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var ctx: Context = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

private fun systemBrightness(context: Context): Int = runCatching {
    Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
}.getOrDefault(128)

private fun fmtMs(ms: Long): String {
    val s = ms / 1000
    return "%02d:%02d".format(s / 60, s % 60)
}

/**
 * 评论面板：底部弹出，评论列表触底翻页；点击带回复的评论原地展开回复。
 */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CommentsSheet(
    video: DyVideo,
    repo: CoreRepository,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var comments by remember(video.id) { mutableStateOf<List<DyComment>>(emptyList()) }
    var hasMore by remember(video.id) { mutableStateOf(false) }
    var guestLimited by remember(video.id) { mutableStateOf(false) }
    var loading by remember(video.id) { mutableStateOf(true) }
    var loadingMore by remember(video.id) { mutableStateOf(false) }
    var error by remember(video.id) { mutableStateOf<String?>(null) }
    var expandedId by remember(video.id) { mutableStateOf<String?>(null) }
    var replies by remember(video.id) { mutableStateOf<List<DyComment>>(emptyList()) }
    var repliesLoading by remember(video.id) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val seenIds = remember(video.id) { mutableSetOf<String>() }

    LaunchedEffect(video.id) {
        try {
            val res = repo.dyComments(video.id, reset = true)
            comments = res.items
            hasMore = res.hasMore
            guestLimited = res.guestLimited
        } catch (t: Throwable) {
            error = t.message ?: "评论加载失败"
        } finally {
            loading = false
        }
    }

    val shouldLoadMore = remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = listState.layoutInfo.totalItemsCount
            total > 0 && last >= total - 3
        }
    }
    LaunchedEffect(shouldLoadMore.value, comments.size) {
        if (shouldLoadMore.value && !loading && !loadingMore && hasMore) {
            loadingMore = true
            try {
                val res = repo.dyComments(video.id, reset = false)
                val fresh = res.items.filter { seenIds.add(it.id) }
                comments = comments + fresh
                hasMore = res.hasMore
            } catch (_: Throwable) {
            } finally {
                loadingMore = false
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color.White) {
        Column(modifier = Modifier.fillMaxWidth().fillMaxHeight(0.85f).navigationBarsPadding()) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Text(
                    "评论 ${formatCount(video.comments)}",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF141416)
                )
            }
            when {
                loading -> Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    CircularProgressIndicator(color = DAccent, modifier = Modifier.size(24.dp))
                }
                error != null -> Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Text(error ?: "", fontSize = 13.sp, color = Color(0xFF9A9AA0))
                }
                comments.isEmpty() -> Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Text(
                        if (guestLimited) "游客模式看不到评论，登录后可查看" else "还没有评论",
                        fontSize = 13.sp,
                        color = Color(0xFF9A9AA0)
                    )
                }
                else -> LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    comments.forEach { c ->
                        item(key = c.id) {
                            CommentRow(c, highlight = c.id == expandedId) {
                                if (c.replies > 0) {
                                    replies = emptyList()
                                    expandedId = if (expandedId == c.id) null else c.id
                                }
                            }
                        }
                        if (c.id == expandedId) {
                            if (repliesLoading) {
                                item(key = "load-" + c.id) {
                                    CircularProgressIndicator(
                                        color = DAccent,
                                        modifier = Modifier.padding(start = 56.dp, top = 8.dp, bottom = 8.dp).size(18.dp)
                                    )
                                }
                            }
                            items(replies, key = { "r-" + it.id }) { r ->
                                CommentRow(r, indent = true, onClick = null)
                            }
                        }
                    }
                }
            }
        }
    }

    // 展开某条评论时拉取回复
    LaunchedEffect(expandedId) {
        val cid = expandedId ?: return@LaunchedEffect
        repliesLoading = true
        try {
            replies = repo.dyReplies(video.id, cid, reset = true).items
        } catch (_: Throwable) {
            replies = emptyList()
        } finally {
            repliesLoading = false
        }
    }
}

@Composable
private fun CommentRow(
    c: DyComment,
    indent: Boolean = false,
    highlight: Boolean = false,
    onClick: (() -> Unit)?
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (highlight) Color(0x0A000000) else Color.Transparent)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = if (indent) 56.dp else 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp)
    ) {
        AsyncImage(
            model = CoreManager.imageUrl("dy", c.avatar.ifBlank { null }),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(if (indent) 26.dp else 34.dp).clip(CircleShape).background(Color(0xFFEDEDF0))
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                c.author.ifBlank { "抖音用户" },
                fontSize = 12.sp,
                color = Color(0xFF6E6E73),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val body = if (c.replyTo.isNotBlank()) "回复 @${c.replyTo}：${c.text}" else c.text
            Text(
                body,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                color = Color(0xFF141416),
                modifier = Modifier.padding(top = 3.dp)
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 5.dp)) {
                Text(formatTime(c.createdAt), fontSize = 11.sp, color = Color(0xFF9A9AA0))
                if (c.place.isNotBlank()) {
                    Text("  · ${c.place}", fontSize = 11.sp, color = Color(0xFF9A9AA0), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.weight(1f))
                if (c.replies > 0) {
                    Text(
                        "${formatCount(c.replies)}条回复 >",
                        fontSize = 11.sp,
                        color = Color(0xFF6E6E73),
                        modifier = Modifier.padding(end = 14.dp)
                    )
                }
                Text("\u2665 ${formatCount(c.likes)}", fontSize = 11.sp, color = Color(0xFF6E6E73))
            }
        }
    }
}

private fun formatTime(ts: Long): String {
    if (ts <= 0) return ""
    val ms = if (ts < 10_000_000_000L) ts * 1000 else ts
    val diff = System.currentTimeMillis() - ms
    return when {
        diff < 60_000 -> "刚刚"
        diff < 3_600_000 -> "${diff / 60_000}分钟前"
        diff < 86_400_000 -> "${diff / 3_600_000}小时前"
        diff < 30L * 86_400_000 -> "${diff / 86_400_000}天前"
        else -> {
            val c = java.util.Calendar.getInstance().apply { timeInMillis = ms }
            "%d-%02d-%02d".format(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ExoPlayerSurface(
    url: String,
    isActive: Boolean,
    isPlayingRequested: Boolean,
    onError: (String) -> Unit,
    onPlayerReady: (ExoPlayer?) -> Unit,
    onEnded: () -> Unit = {}
) {
    val context = LocalContext.current
    val player = remember(url, context) {
        ExoPlayer.Builder(context).build().apply {
            setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING)
        }
    }

    DisposableEffect(player) {
        onPlayerReady(player)
        onDispose {
            onPlayerReady(null)
            player.release()
        }
    }

    LaunchedEffect(url, player) {
        player.setMediaItem(
            MediaItem.Builder().setUri(url)
                .setMimeType(MimeTypes.APPLICATION_MP4)
                .build()
        )
        player.prepare()
    }

    // 只有当前页会播放：预加载中的下一页只缓冲，不出声也不走时长
    // （否则它会在后台播完，滑过去时停在最后一帧、不播也不自动跳走）
    LaunchedEffect(isActive, isPlayingRequested, player) {
        if (isActive && isPlayingRequested) {
            // 播完自动跳到下一条后，再滑回来看的，从头重播
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            player.play()
        } else {
            player.pause()
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                onError(error.errorCodeName.ifBlank { "播放错误" })
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                // 播完自动滑到下一条（只在当前页触发）
                if (playbackState == Player.STATE_ENDED && isActive) onEnded()
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                setPlayer(player)
            }
        },
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
private fun RailItem(glyph: String, count: String, glyphColor: Color, onClick: (() -> Unit)? = null) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            // 深色半透明底 + 文字描边阴影，亮画面上也看得清
            modifier = Modifier.size(40.dp).clip(CircleShape).background(Color(0x4D000000))
        ) {
            Text(
                glyph,
                fontSize = 17.sp,
                color = glyphColor,
                fontWeight = FontWeight.Bold,
                style = androidx.compose.ui.text.TextStyle(shadow = railShadow)
            )
        }
        Text(
            count,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            style = androidx.compose.ui.text.TextStyle(shadow = railShadow)
        )
    }
}

private val railShadow = androidx.compose.ui.graphics.Shadow(
    color = Color.Black,
    blurRadius = 4f,
    offset = androidx.compose.ui.geometry.Offset(0f, 1f)
)

@Composable
private fun GlassCircle(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(36.dp).clip(CircleShape).background(Color(0x21FFFFFF)).clickable(onClick = onClick)
    ) { content() }
}
