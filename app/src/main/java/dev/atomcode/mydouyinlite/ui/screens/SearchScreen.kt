package dev.atomcode.mydouyinlite.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.atomcode.mydouyinlite.data.CoreRepository
import dev.atomcode.mydouyinlite.data.model.DyHotItem
import dev.atomcode.mydouyinlite.data.model.DyVideo
import dev.atomcode.mydouyinlite.ui.theme.DAccent
import dev.atomcode.mydouyinlite.ui.theme.DAccentWeak
import dev.atomcode.mydouyinlite.ui.theme.DBackground
import dev.atomcode.mydouyinlite.ui.theme.DSurface
import dev.atomcode.mydouyinlite.ui.theme.DText
import dev.atomcode.mydouyinlite.ui.theme.DText2
import dev.atomcode.mydouyinlite.ui.theme.DText3
import kotlinx.coroutines.launch

// 核心返回的原始报错是 "dy: /aweme/v1/web/search/item/ status 2483" 这种，转成用户能看懂的话
private fun friendlyError(raw: String): String {
    if (raw.contains("need_login")) {
        return "搜索需要登录抖音\n到「设置 → 扫码登录」后再来搜索"
    }
    val code = Regex("status (\\d+)").find(raw)?.groupValues?.getOrNull(1) ?: return raw
    return "抖音拒绝了这次搜索（状态 $code）\n游客身份可能被要求验证，稍后再试"
}

/**
 * 搜索页（全屏覆盖）：顶部搜索框，未搜索时展示抖音热搜榜，
 * 提交关键词后切换为双列结果网格（触底翻页），点击卡片进竖滑播放页。
 */
@Composable
fun SearchScreen(
    repo: CoreRepository,
    onClose: () -> Unit,
    onOpenVideo: (List<DyVideo>, Int, String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    var input by remember { mutableStateOf("") }
    var hot by remember { mutableStateOf<List<DyHotItem>>(emptyList()) }
    var results by remember { mutableStateOf<List<DyVideo>>(emptyList()) }
    var keyword by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val gridState = rememberLazyGridState()
    val seenIds = remember { mutableSetOf<String>() }

    suspend fun search(kw: String, reset: Boolean) {
        if (reset) {
            // 先切到结果页给出加载态，出错时错误才有地方显示
            seenIds.clear()
            results = emptyList()
            keyword = kw
            loading = true
            error = null
        } else {
            loadingMore = true
        }
        try {
            val fresh = repo.dySearch(kw, reset).filter { it.isVideoLike && seenIds.add(it.id) }
            results = if (reset) fresh else results + fresh
            error = if (reset && fresh.isEmpty()) "没有搜到「$kw」相关的视频" else null
        } catch (t: Throwable) {
            error = friendlyError(t.message ?: "搜索失败")
        } finally {
            loading = false
            loadingMore = false
        }
    }

    fun submit() {
        val kw = input.trim()
        if (kw.isEmpty()) return
        keyboard?.hide()
        scope.launch { search(kw, reset = true) }
    }

    LaunchedEffect(Unit) {
        runCatching { repo.dyHot() }.onSuccess { hot = it }
        focusRequester.requestFocus()
    }

    BackHandler(enabled = keyword != null) {
        keyword = null
        results = emptyList()
        error = null
    }
    BackHandler(enabled = keyword == null, onBack = onClose)

    val shouldLoadMore = remember {
        derivedStateOf {
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = gridState.layoutInfo.totalItemsCount
            total > 0 && last >= total - 4
        }
    }
    LaunchedEffect(shouldLoadMore.value, results.size) {
        val kw = keyword ?: return@LaunchedEffect
        if (shouldLoadMore.value && !loading && !loadingMore && error == null && results.isNotEmpty()) {
            search(kw, reset = false)
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(DBackground).statusBarsPadding().imePadding()) {        // 顶部：返回 / 搜索框 / 搜索按钮
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 16.dp)
        ) {
            IconButton(onClick = {
                if (keyword != null) {
                    keyword = null
                    results = emptyList()
                    error = null
                } else onClose()
            }, modifier = Modifier.size(34.dp).clip(CircleShape).background(DSurface)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = DText2, modifier = Modifier.size(17.dp))
            }
            Spacer(Modifier.width(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(19.dp))
                    .background(DSurface)
                    .padding(horizontal = 12.dp)
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = DText3, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, color = DText),
                    cursorBrush = SolidColor(DAccent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit() }),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (input.isEmpty()) Text("搜索抖音视频", fontSize = 14.sp, color = DText3)
                            inner()
                        }
                    },
                    modifier = Modifier.weight(1f).focusRequester(focusRequester)
                )
                if (input.isNotEmpty()) {
                    Text(
                        "✕",
                        fontSize = 13.sp,
                        color = DText3,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { input = "" }
                            .padding(4.dp)
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(
                "搜索",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = DAccent,
                modifier = Modifier.clickable { submit() }.padding(vertical = 6.dp)
            )
        }

        Box(modifier = Modifier.fillMaxSize()) {
            val kw = keyword
            if (kw == null) {
                // 抖音热搜榜
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    item {
                        Text(
                            "抖音热搜",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = DText,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                        )
                    }
                    items(hot, key = { it.word }) { item ->
                        val rank = hot.indexOf(item) + 1
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    input = item.word
                                    scope.launch { search(item.word, reset = true) }
                                }
                                .padding(horizontal = 18.dp, vertical = 11.dp)
                        ) {
                            Text(
                                rank.toString(),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (rank <= 3) DAccent else DText3,
                                modifier = Modifier.width(28.dp)
                            )
                            Text(
                                item.word,
                                fontSize = 14.sp,
                                color = DText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(formatCount(item.value), fontSize = 11.sp, color = DText3)
                        }
                    }
                    if (hot.isEmpty() && !loading) {
                        item {
                            Text(
                                "热搜榜加载中…",
                                fontSize = 13.sp,
                                color = DText3,
                                modifier = Modifier.padding(18.dp)
                            )
                        }
                    }
                }
            } else {
                when {
                    loading -> CircularProgressIndicator(color = DAccent, modifier = Modifier.align(Alignment.Center).size(26.dp))
                    error != null && results.isEmpty() -> Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.align(Alignment.Center).padding(24.dp)
                    ) {
                        Text(error ?: "", fontSize = 13.sp, color = DText3)
                        Text(
                            "重试",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = DAccent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(DAccentWeak)
                                .clickable { scope.launch { search(kw, reset = true) } }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                    else -> LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(results, key = { it.id }) { item ->
                            VideoGridCard(item = item) {
                                val idx = results.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                                onOpenVideo(results, idx, kw)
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
}
