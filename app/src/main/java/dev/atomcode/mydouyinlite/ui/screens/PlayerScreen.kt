package dev.atomcode.mydouyinlite.ui.screens

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import dev.atomcode.mydouyinlite.data.CoreRepository
import dev.atomcode.mydouyinlite.data.HistoryItem
import dev.atomcode.mydouyinlite.data.HistoryStore
import dev.atomcode.mydouyinlite.data.model.DyVideo
import dev.atomcode.mydouyinlite.ui.theme.DAccent
import kotlinx.coroutines.launch

/**
 * 竖滑播放页（设计稿 · 详细页）：
 * 上下滑切换视频（HorizontalPager 竖排），右侧互动栏，底部作者/描述，
 * 顶部返回 / 标题 / 更多。视频经核心代理起播（带抖音 Referer）。
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    playlist: List<DyVideo>,
    startIndex: Int,
    sourceLabel: String,
    repo: CoreRepository,
    historyStore: HistoryStore,
    onClose: () -> Unit
) {
    val pagerState = rememberPagerState(
        initialPage = startIndex.coerceIn(0, (playlist.size - 1).coerceAtLeast(0))
    ) { playlist.size }

    BackHandler(onBack = onClose)

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(
            state = pagerState,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            PlayerPage(
                video = playlist[page],
                isActive = pagerState.currentPage == page,
                sourceLabel = sourceLabel,
                repo = repo,
                historyStore = historyStore
            )
        }

        // 顶部：返回 / 标题 / 更多（设计稿 dp-top）
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(top = 24.dp, horizontal = 16.dp)
                .align(Alignment.TopStart)
        ) {
            GlassCircle(onClick = onClose) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                sourceLabel,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xEBFFFFFF),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.width(140.dp)
            )
            Spacer(Modifier.weight(1f))
            GlassCircle(onClick = { }) {
                Icon(
                    Icons.Default.MoreHoriz,
                    contentDescription = "更多",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayerPage(
    video: DyVideo,
    isActive: Boolean,
    sourceLabel: String,
    repo: CoreRepository,
    historyStore: HistoryStore
) {
    var proxyUrl by remember(video.id) { mutableStateOf<String?>(null) }
    var routeId by remember(video.id) { mutableStateOf("") }
    var error by remember(video.id) { mutableStateOf<String?>(null) }
    var isPlaying by remember(video.id) { mutableStateOf(true) }

    // 起播：经核心注册代理路由（带抖音 Referer），成功后记入观看历史
    LaunchedEffect(isActive, video.id) {
        if (isActive && proxyUrl == null && video.playUrl.isNotBlank()) {
            error = null
            runCatching { repo.dyPlay(video.playUrl) }
                .onSuccess { res ->
                    routeId = res.routeId
                    proxyUrl = res.proxyUrl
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
                .onFailure { error = it.message ?: "起播失败" }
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
                onTogglePlay = { isPlaying = !isPlaying },
                onError = { error = it }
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
                        .clickable { error = null }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }

        // 暂停时中央播放键（设计稿 dp-center）
        if (!isPlaying && proxyUrl != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(Color(0x24FFFFFF))
                    .clickable { isPlaying = true }
            ) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = "播放",
                    tint = Color.White,
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        // 右侧互动栏（设计稿 dp-rail：点赞/评论/收藏/分享）
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 12.dp, bottom = 200.dp)
        ) {
            RailItem("♥", formatCount(video.likes), Color(0xFFFF4D6A))
            RailItem("💬", formatCount(video.comments), Color.White)
            RailItem("★", formatCount(video.collects), Color.White)
            RailItem("↗", "分享", Color.White)
        }

        // 底部：作者 + 描述（设计稿 dp-bottom）
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE0000000))))
                .padding(start = 16.dp, end = 16.dp, top = 52.dp, bottom = 18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1E2430))
                ) {
                    Text("🎬", fontSize = 15.sp)
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "@${video.author}",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "+ 关注",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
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

@OptIn(UnstableApi::class)
@Composable
private fun ExoPlayerSurface(
    url: String,
    isActive: Boolean,
    isPlayingRequested: Boolean,
    onTogglePlay: () -> Unit,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    val player = remember(url, context) {
        ExoPlayer.Builder(context).build().apply {
            setVideoScalingMode(androidx.media3.common.C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING)
        }
    }

    DisposableEffect(player) {
        onDispose { player.release() }
    }

    LaunchedEffect(url, player) {
        player.setMediaItem(MediaItem.Builder().setUri(url).build())
        player.prepare()
    }

    LaunchedEffect(isActive, isPlayingRequested, player) {
        if (isActive && isPlayingRequested) player.play() else player.pause()
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                onError(error.errorCodeName.ifBlank { "播放错误" })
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
        modifier = Modifier
            .fillMaxSize()
            .clickable(onClick = onTogglePlay)
    )
}

@Composable
private fun RailItem(glyph: String, count: String, glyphColor: Color) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Color(0x21FFFFFF))
        ) {
            Text(glyph, fontSize = 17.sp, color = glyphColor, fontWeight = FontWeight.Bold)
        }
        Text(count, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(0xDBFFFFFF))
    }
}

@Composable
private fun GlassCircle(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(Color(0x21FFFFFF))
            .clickable(onClick = onClick)
    ) { content() }
}

private fun formatCount(n: Long): String = when {
    n >= 100_000_000 -> String.format("%.1f亿", n / 100_000_000.0)
    n >= 10_000 -> String.format("%.1f万", n / 10_000.0)
    else -> n.toString()
}