package dev.atomcode.mydouyinlite.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.atomcode.mydouyinlite.core.CoreManager
import dev.atomcode.mydouyinlite.data.CoreRepository
import dev.atomcode.mydouyinlite.data.model.DyVideo
import dev.atomcode.mydouyinlite.ui.theme.DAccent
import dev.atomcode.mydouyinlite.ui.theme.DAccentWeak
import dev.atomcode.mydouyinlite.ui.theme.DBackground
import dev.atomcode.mydouyinlite.ui.theme.DSurface
import dev.atomcode.mydouyinlite.ui.theme.DText
import dev.atomcode.mydouyinlite.ui.theme.DText2
import dev.atomcode.mydouyinlite.ui.theme.DText3
import kotlinx.coroutines.launch

/**
 * 抖音源首页（设计稿 · 源首页）：顶部返回+标题+搜索，频道 chips，双列 3:4 卡片网格。
 * 卡片点击 → 竖滑播放页。竖屏只推竖屏视频（宽高过滤）。
 */
@Composable
fun DouyinSourceScreen(
    repo: CoreRepository,
    onBack: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenVideo: (List<DyVideo>, Int, String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val coreState by CoreManager.state.collectAsState()

    var videos by remember { mutableStateOf<List<DyVideo>>(emptyList()) }
    var tabs by remember { mutableStateOf<List<dev.atomcode.mydouyinlite.data.model.DyTab>>(emptyList()) }
    var selectedTab by remember { mutableStateOf(0) }
    var selectedTabLabel by remember { mutableStateOf("全部") }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val gridState = rememberLazyGridState()
    val seenIds = remember { mutableSetOf<String>() }

    suspend fun loadPicks(tab: Int, label: String, reset: Boolean) {
        if (reset) {
            seenIds.clear()
            loading = true
            error = null
        } else {
            loadingMore = true
        }
        try {
            val res = repo.dyPicks(tab, reset)
            if (res.tabs.isNotEmpty() && tabs.isEmpty()) tabs = res.tabs
            val fresh = res.items.filter { it.isVideoLike && seenIds.add(it.id) }
            videos = if (reset) fresh else videos + fresh
            selectedTab = tab
            selectedTabLabel = label
            error = if (fresh.isEmpty() && reset) "这一频道暂时没有可播视频" else null
        } catch (t: Throwable) {
            error = t.message ?: "加载失败"
        } finally {
            loading = false
            loadingMore = false
        }
    }

    LaunchedEffect(Unit) {
        if (videos.isEmpty()) loadPicks(0, "全部", reset = true)
    }

    // 触底加载：距底部 6 条以内自动拉下一页
    val shouldLoadMore = remember {
        derivedStateOf {
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = gridState.layoutInfo.totalItemsCount
            total > 0 && last >= total - 4
        }
    }
    LaunchedEffect(shouldLoadMore.value, videos.size, coreState) {
        if (shouldLoadMore.value && !loading && !loadingMore && error == null && videos.isNotEmpty()) {
            loadPicks(selectedTab, selectedTabLabel, reset = false)
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(DBackground).statusBarsPadding()) {
        // 顶部：返回 / 标题 / 搜索
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 16.dp)
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(34.dp).clip(CircleShape).background(DSurface)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = DText2, modifier = Modifier.size(17.dp))
            }
            Spacer(Modifier.width(10.dp))
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black)) {
                Text("\u266A", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(8.dp))
            Text("抖音", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = DText)
            Spacer(Modifier.width(8.dp))
            Text(selectedTabLabel, fontSize = 11.sp, color = DText3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onOpenSearch, modifier = Modifier.size(36.dp).clip(CircleShape).background(DSurface)) {
                Icon(Icons.Default.Search, contentDescription = "搜索", tint = DText2, modifier = Modifier.size(18.dp))
            }
        }

        // 频道 chips
        if (tabs.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 6.dp)
                    .padding(bottom = 12.dp)
            ) {
                tabs.forEach { tab ->
                    val sel = tab.id == selectedTab
                    Text(
                        tab.name,
                        fontSize = 13.sp,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (sel) DAccent else DText2,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (sel) DAccentWeak else DSurface)
                            .clickable {
                                if (!sel && !loading && !loadingMore) scope.launch { loadPicks(tab.id, tab.name, reset = true) }
                            }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            }
        }

        // 内容区
        Box(modifier = Modifier.fillMaxSize()) {
            when {
                loading -> CircularProgressIndicator(color = DAccent, modifier = Modifier.align(Alignment.Center).size(26.dp))
                error != null && videos.isEmpty() -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.align(Alignment.Center).padding(24.dp)
                ) {
                    Text(error ?: "加载失败", fontSize = 13.sp, color = DText3)
                    Text(
                        "重试",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = DAccent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(DAccentWeak)
                            .clickable { scope.launch { loadPicks(selectedTab, selectedTabLabel, reset = true) } }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
                else -> LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(videos, key = { it.id }) { item ->
                        VideoGridCard(item = item) {
                            onOpenVideo(videos, videos.indexOfFirst { it.id == item.id }.coerceAtLeast(0), selectedTabLabel)
                        }
                    }
                    if (loadingMore) {
                        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
                            ) {
                                CircularProgressIndicator(color = DAccent, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

internal val DyVideo.isVideoLike: Boolean
    get() = !isLive && playUrl.isNotBlank()

// 刷流补充来源用的：可播且不是超长视频（横竖屏不限）
internal val DyVideo.isShortLike: Boolean
    get() = isVideoLike && (durationMs <= 0 || durationMs <= 5 * 60_000)

// 适合全屏竖刷的：可播、是竖屏、且不是超长视频（超过 5 分钟的不进刷流）。
// 竖屏判断优先用宽高；没有宽高时看比例标记（1080p/720p 是横屏，1280 等是竖屏）
internal val DyVideo.isFeedLike: Boolean
    get() = isVideoLike && (durationMs <= 0 || durationMs <= 5 * 60_000) && when {
        width > 0 && height > 0 -> height >= width
        ratio.isNotBlank() -> !ratio.endsWith("p")
        else -> true
    }

internal fun formatCount(n: Long): String = when {
    n >= 100_000_000 -> String.format("%.1f亿", n / 100_000_000.0)
    n >= 10_000 -> String.format("%.1f万", n / 10_000.0)
    else -> n.toString()
}

@Composable
internal fun VideoGridCard(item: DyVideo, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(3f / 4f)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = CoreManager.imageUrl("dy", item.cover.ifBlank { item.poster }),
            contentDescription = item.desc,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        // 底部渐变遮罩（设计稿 thumb::after）
        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color(0x29000000),
                    0.26f to Color.Transparent,
                    0.52f to Color.Transparent,
                    1f to Color(0xB8000000)
                )
            )
        )
        // 左上来源角标
        Text(
            "抖音",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xE0000000))
                .padding(horizontal = 8.dp, vertical = 3.dp)
        )
        // 右上点赞角标
        Text(
            "\u2665 ${formatCount(item.likes)}",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0x6B000000))
                .padding(horizontal = 8.dp, vertical = 3.dp)
        )
        // 底部标题 + 作者
        Column(
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(10.dp)
        ) {
            Text(
                item.desc.ifBlank { item.author },
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 17.sp
            )
            Text(
                "@${item.author}",
                fontSize = 11.sp,
                color = Color(0xC7FFFFFF),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}