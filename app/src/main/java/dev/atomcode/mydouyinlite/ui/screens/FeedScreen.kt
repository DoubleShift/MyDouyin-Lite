package dev.atomcode.mydouyinlite.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.atomcode.mydouyinlite.data.CoreRepository
import dev.atomcode.mydouyinlite.data.HistoryStore
import dev.atomcode.mydouyinlite.data.model.DyVideo
import dev.atomcode.mydouyinlite.ui.theme.DAccent
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 刷视频流（打开即进）：全屏竖滑，上滑下一条，播完自动下一条。
 * 数据来自抖音电脑版“推荐”流，只保留竖屏视频；滑到倒数几条时自动拉下一批。
 */
@Composable
fun FeedScreen(
    repo: CoreRepository,
    historyStore: HistoryStore,
    onOpenMenu: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var videos by remember { mutableStateOf<List<DyVideo>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var exhausted by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshKey by remember { mutableStateOf(0) }
    val seen = remember { mutableSetOf<String>() }
    var commentsOpen by remember { mutableStateOf(false) }
    var commentsVideo by remember { mutableStateOf<DyVideo?>(null) }

    var emptyRounds by remember { mutableStateOf(0) }

    suspend fun load(reset: Boolean) {
        // 数据源是抖音电脑版“推荐”流：每次返回一批新推荐，可无限刷，且以竖屏为主
        var fresh: List<DyVideo> = emptyList()
        var tries = 0
        while (tries < 3) {
            runCatching { repo.dyFeed() }
                .onSuccess { list ->
                    fresh = fresh + list.filter { v -> v.isFeedLike && seen.add(v.id) }
                }
                .onFailure { if (fresh.isEmpty()) throw it }
            tries++
            if (fresh.size >= 6) break
        }
        // 推荐流这轮没凑到竖屏：从“全部”频道补，横屏也要，保证刷得下去
        if (fresh.isEmpty()) {
            runCatching { repo.dyPicks(0, reset) }
                .onSuccess { list ->
                    fresh = list.items.filter { v -> v.isVideoLike && seen.add(v.id) }
                }
                .onFailure { if (fresh.isEmpty()) throw it }
        }
        if (reset) {
            videos = fresh
            emptyRounds = 0
        } else {
            videos = videos + fresh
            // 连续两轮都空才算到底
            if (fresh.isEmpty()) emptyRounds++ else emptyRounds = 0
            if (emptyRounds >= 2) exhausted = true
        }
    }

    LaunchedEffect(refreshKey) {
        loading = true
        error = null
        exhausted = false
        seen.clear()
        try {
            load(reset = true)
        } catch (t: Throwable) {
            error = t.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    val pagerState = rememberPagerState(initialPage = 0) { videos.size }
    val current = pagerState.currentPage

    // 滑到倒数第 2 条就拉下一批；一轮没拉到就再试一轮
    LaunchedEffect(current, videos.size, exhausted) {
        if (videos.isNotEmpty() && !exhausted && !loadingMore && current >= videos.size - 2) {
            loadingMore = true
            try {
                val before = videos.size
                load(reset = false)
                if (videos.size == before && !exhausted) load(reset = false)
            } catch (_: Throwable) {
            } finally {
                loadingMore = false
            }
        }
    }

    // 滑到最后一条又没有更多时，停留 3 秒自动刷新
    LaunchedEffect(current, videos.size, exhausted, loadingMore) {
        if (exhausted && videos.isNotEmpty() && current == videos.lastIndex) {
            delay(3000)
            refreshKey++
        }
    }

    BackHandler(enabled = !commentsOpen, onBack = onOpenMenu)

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        when {
            loading && videos.isEmpty() -> Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                CircularProgressIndicator(color = DAccent, modifier = Modifier.size(28.dp))
            }
            videos.isEmpty() -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.align(Alignment.Center).padding(24.dp)
            ) {
                Text(error ?: "暂时没有刷到视频", fontSize = 13.sp, color = Color(0x8AFFFFFF), textAlign = TextAlign.Center)
                Text(
                    if (error != null) "重试" else "换一批",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(DAccent)
                        .clickable { refreshKey++ }
                        .padding(horizontal = 18.dp, vertical = 8.dp)
                )
            }
            else -> VerticalPager(
                state = pagerState,
                key = { i -> videos[i].id },
                modifier = Modifier.fillMaxSize()
            ) { page ->
                PlayerPage(
                    video = videos[page],
                    isActive = pagerState.currentPage == page && !commentsOpen,
                    sourceLabel = "推荐",
                    repo = repo,
                    historyStore = historyStore,
                    onOpenComments = {
                        commentsVideo = videos[page]
                        commentsOpen = true
                    },
                    isNext = pagerState.currentPage + 1 == page,
                    verticalGestures = false,
                    onEnded = {
                        if (pagerState.currentPage == page && page < videos.lastIndex) {
                            scope.launch { pagerState.animateScrollToPage(page + 1) }
                        }
                    }
                )
            }
        }

        // 顶栏：左侧进网格选视频，右侧刷新
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(52.dp)
                .padding(horizontal = 12.dp)
                .align(Alignment.TopStart)
        ) {
            Icon(
                Icons.Default.GridView,
                contentDescription = "网格选视频",
                tint = Color.White,
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color(0x33000000))
                    .padding(8.dp)
                    .clickable(onClick = onOpenMenu)
            )
            Spacer(Modifier.weight(1f))
            Text("推荐", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color(0xEBFFFFFF))
            Spacer(Modifier.weight(1f))
            Icon(
                Icons.Default.Refresh,
                contentDescription = "换一批",
                tint = Color.White,
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color(0x33000000))
                    .padding(8.dp)
                    .clickable { refreshKey++ }
            )
        }

        if (exhausted && videos.isNotEmpty() && current == videos.lastIndex) {
            Text(
                "暂时没有更多了，马上换一批…",
                fontSize = 12.sp,
                color = Color(0xB3FFFFFF),
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 60.dp)
            )
        }

        commentsVideo?.let { v ->
            CommentsSheet(video = v, repo = repo, onDismiss = {
                commentsVideo = null
                commentsOpen = false
            })
        }
    }
}
