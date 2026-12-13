package dev.atomcode.mydouyinlite.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.atomcode.mydouyinlite.BuildConfig
import dev.atomcode.mydouyinlite.core.CoreManager
import dev.atomcode.mydouyinlite.core.CoreState
import dev.atomcode.mydouyinlite.data.CoreRepository
import dev.atomcode.mydouyinlite.data.model.DyUser
import dev.atomcode.mydouyinlite.ui.theme.DAccent
import dev.atomcode.mydouyinlite.ui.theme.DAccentWeak
import dev.atomcode.mydouyinlite.ui.theme.DBackground
import dev.atomcode.mydouyinlite.ui.theme.DSurface
import dev.atomcode.mydouyinlite.ui.theme.DSurface2
import dev.atomcode.mydouyinlite.ui.theme.DText
import dev.atomcode.mydouyinlite.ui.theme.DText2
import dev.atomcode.mydouyinlite.ui.theme.DText3
import kotlinx.coroutines.launch

/**
 * 设置页：核心运行状态 + 抖音账号 + 关于信息。
 */
@Composable
fun SettingsScreen(repo: CoreRepository) {
    val coreState by CoreManager.state.collectAsState()

    Column(
        modifier = Modifier.fillMaxSize().background(DBackground).statusBarsPadding().padding(horizontal = 18.dp)
    ) {
        Spacer(Modifier.height(14.dp))
        Text("设置", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = DText)
        Spacer(Modifier.height(16.dp))

        Text("核心", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = DText3, letterSpacing = 0.8.sp)
        Spacer(Modifier.height(8.dp))
        SectionCard {
            InfoRow("数据核心", when (val cs = coreState) {
                is CoreState.Ready -> "Rust 核心运行中"
                is CoreState.Error -> "核心异常：${cs.message}"
                CoreState.Initializing -> "核心启动中"
            })
        }

        Spacer(Modifier.height(18.dp))
        Text("抖音账号", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = DText3, letterSpacing = 0.8.sp)
        Spacer(Modifier.height(8.dp))
        LoginCard(repo)

        Spacer(Modifier.height(18.dp))
        Text("关于", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = DText3, letterSpacing = 0.8.sp)
        Spacer(Modifier.height(8.dp))
        SectionCard {
            InfoRow("应用", "MyDouyin Lite ${BuildConfig.VERSION_NAME}")
            InfoRow("内容来源", "抖音网页公开接口")
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "数据来自抖音网页公开接口，仅供个人学习使用。",
            fontSize = 11.sp,
            color = DText3,
            lineHeight = 16.sp,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center
        )
    }
}

/**
 * 抖音账号：显示登录状态，登录/退出登录。
 * 游客身份搜索会被抖音拒绝，登录后才能搜。
 */
@Composable
private fun LoginCard(repo: CoreRepository) {
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf<DyUser?>(null) }
    var checking by remember { mutableStateOf(true) }
    var showLogin by remember { mutableStateOf(false) }

    fun refresh() {
        scope.launch {
            checking = true
            val res = runCatching { repo.dySelf() }.getOrNull()
            user = res?.takeIf { it.loggedIn }?.user
            checking = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    SectionCard {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    if (checking) "检查中…" else user?.let { "已登录：${it.name.ifBlank { "抖音用户" }}" } ?: "未登录（游客）",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = DText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    if (user == null) "登录" else "退出登录",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = DAccent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (user == null) DAccentWeak else DSurface2)
                        .clickable {
                            if (user == null) showLogin = true
                            else scope.launch {
                                repo.dyLogout()
                                refresh()
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
            if (!checking && user == null) {
                Text(
                    "游客身份无法搜索，登录后可解锁搜索",
                    fontSize = 11.sp,
                    color = DText3,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }

    // 登录页：全屏覆盖
    if (showLogin) {
        LoginWebViewScreen(
            repo = repo,
            onClose = { showLogin = false },
            onLoggedIn = {
                showLogin = false
                refresh()
            }
        )
    }
}

@Composable
private fun SectionCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(DSurface)
            .padding(vertical = 4.dp),
        content = content
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(label, fontSize = 14.sp, color = DText2, modifier = Modifier.weight(1f))
        Spacer(Modifier.height(0.dp))
        Text(
            value,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = DText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp)
        )
    }
}
