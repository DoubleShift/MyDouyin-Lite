package dev.atomcode.mydouyinlite.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.atomcode.mydouyinlite.data.CoreRepository
import dev.atomcode.mydouyinlite.data.HistoryStore
import dev.atomcode.mydouyinlite.data.model.DyVideo
import dev.atomcode.mydouyinlite.ui.screens.DouyinSourceScreen
import dev.atomcode.mydouyinlite.ui.screens.FeedScreen
import dev.atomcode.mydouyinlite.ui.screens.HistoryScreen
import dev.atomcode.mydouyinlite.ui.screens.LoginWebViewScreen
import dev.atomcode.mydouyinlite.ui.screens.LauncherScreen
import dev.atomcode.mydouyinlite.ui.screens.PlayerScreen
import dev.atomcode.mydouyinlite.ui.screens.SearchScreen
import dev.atomcode.mydouyinlite.ui.screens.SettingsScreen
import dev.atomcode.mydouyinlite.ui.theme.DAccent
import dev.atomcode.mydouyinlite.ui.theme.DBackground
import dev.atomcode.mydouyinlite.ui.theme.DText3
import dev.atomcode.mydouyinlite.ui.theme.MyDouyinLiteTheme

/**
 * 主壳：白色主题 + 底部 4 槽导航（首页 / 历史 / 设置 / 我的），对齐设计稿 v2。
 * 流程：首页磁贴 → 抖音源首页（卡片网格）→ 竖滑播放页（全屏覆盖）。
 * 「我的」暂时并入设置页内容（单人本地使用）。
 */
@Composable
fun MainShell(repo: CoreRepository) {
    val context = LocalContext.current
    val historyStore = remember { HistoryStore(context) }

    MyDouyinLiteTheme {
        var selectedTab by rememberSaveable { mutableStateOf(0) }
        // 只有一个源可用时直接进抖音源首页，跳过磁贴导航
        var inDouyinSource by rememberSaveable { mutableStateOf(true) }
        var playerPlaylist by remember { mutableStateOf<List<DyVideo>?>(null) }
        var playerStartIndex by remember { mutableStateOf(0) }
        var playerSourceLabel by rememberSaveable { mutableStateOf("推荐") }

        // 竖滑播放页：全屏覆盖
        playerPlaylist?.let { playlist ->
            PlayerScreen(
                playlist = playlist,
                startIndex = playerStartIndex,
                sourceLabel = playerSourceLabel,
                repo = repo,
                historyStore = historyStore,
                onClose = { playerPlaylist = null }
            )
            return@MyDouyinLiteTheme
        }

        // 刷视频流：打开即进，全屏覆盖；左上角进入网格/历史/设置
        var inFeed by rememberSaveable { mutableStateOf(true) }
        if (inFeed) {
            FeedScreen(
                repo = repo,
                historyStore = historyStore,
                onOpenMenu = { inFeed = false }
            )
            return@MyDouyinLiteTheme
        }

        // 搜索页：全屏覆盖
        var showSearch by rememberSaveable { mutableStateOf(false) }
        if (showSearch) {
            SearchScreen(
                repo = repo,
                onClose = { showSearch = false },
                onOpenVideo = { list, index, label ->
                    showSearch = false
                    playerPlaylist = list
                    playerStartIndex = index
                    playerSourceLabel = label
                }
            )
            return@MyDouyinLiteTheme
        }

        // 登录页（内嵌 WebView）：全屏覆盖
        var showLogin by rememberSaveable { mutableStateOf(false) }
        if (showLogin) {
            LoginWebViewScreen(
                repo = repo,
                onClose = { showLogin = false },
                onLoggedIn = { showLogin = false }
            )
            return@MyDouyinLiteTheme
        }

        Column(modifier = Modifier.fillMaxSize().background(DBackground)) {
            Box(modifier = Modifier.weight(1f)) {
                when {
                    inDouyinSource -> DouyinSourceScreen(
                        repo = repo,
                        // 网格的返回 = 回到刷视频流
                        onBack = { inFeed = true },
                        onOpenSearch = { showSearch = true },
                        onOpenVideo = { list, index, label ->
                            playerPlaylist = list
                            playerStartIndex = index
                            playerSourceLabel = label
                        }
                    )
                    selectedTab == 0 -> LauncherScreen(
                        onOpenSource = { source ->
                            if (source == "抖音") inDouyinSource = true
                        }
                    )
                    selectedTab == 1 -> HistoryScreen(historyStore)
                    else -> SettingsScreen(repo = repo, onOpenLogin = { showLogin = true })
                }
            }
            BottomTabBar(selectedTab) { tab ->
                // 「首页」= 回到刷视频流
                if (tab == 0) {
                    inFeed = true
                    return@BottomTabBar
                }
                selectedTab = tab
                inDouyinSource = false
            }
        }
    }
}

@Composable
private fun BottomTabBar(selected: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(DBackground)
            .navigationBarsPadding(),
        horizontalArrangement = Arrangement.spacedBy(0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // RowScope 内可用 weight 均分四槽
        TabItem("首页", Icons.Default.Home, selected == 0, Modifier.weight(1f)) { onSelect(0) }
        TabItem("历史", Icons.Default.History, selected == 1, Modifier.weight(1f)) { onSelect(1) }
        TabItem("设置", Icons.Default.Settings, selected == 2, Modifier.weight(1f)) { onSelect(2) }
        TabItem("我的", Icons.Default.Person, selected == 3, Modifier.weight(1f)) { onSelect(3) }
    }
}

@Composable
private fun TabItem(
    label: String,
    icon: ImageVector,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val color = if (active) DAccent else DText3
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp)
    ) {
        Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(22.dp))
        Text(label, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}