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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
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
 * 设置页：核心运行状态 + 关于信息。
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
 * 抖音账号：显示登录状态，扫码登录/退出登录。
 * 游客身份搜索会被抖音拒绝，登录后才能搜。
 */
@Composable
private fun LoginCard(repo: CoreRepository) {
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf<DyUser?>(null) }
    var checking by remember { mutableStateOf(true) }
    var showQr by remember { mutableStateOf(false) }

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
                if (user == null) "扫码登录" else "退出登录",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = DAccent,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (user == null) DAccentWeak else DSurface2)
                    .clickable {
                        if (user == null) showQr = true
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

    if (showQr) {
        QrLoginDialog(
            repo = repo,
            onSuccess = {
                showQr = false
                refresh()
            },
            onDismiss = { showQr = false }
        )
    }
}

/** 扫码登录弹窗：显示二维码，每 2 秒轮询一次，过期自动换码 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QrLoginDialog(
    repo: CoreRepository,
    onSuccess: () -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var qrUrl by remember { mutableStateOf<String?>(null) }
    var token by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf("正在获取二维码…") }
    var error by remember { mutableStateOf<String?>(null) }

    fun request() {
        scope.launch {
            error = null
            runCatching { repo.dyQrStart() }
                .onSuccess {
                    qrUrl = it.qrcode
                    token = it.token
                    hint = "用抖音 App 扫码，在手机上确认登录"
                }
                .onFailure { error = it.message ?: "获取二维码失败" }
        }
    }

    LaunchedEffect(Unit) { request() }

    // 轮询：status 3 登录成功；4/5 为过期或取消，自动换码
    LaunchedEffect(token) {
        if (token.isBlank()) return@LaunchedEffect
        var expired = false
        while (!expired) {
            kotlinx.coroutines.delay(2000)
            val res = runCatching { repo.dyQrPoll(token) }.getOrNull() ?: continue
            when {
                res.loggedIn -> {
                    hint = "登录成功"
                    onSuccess()
                    return@LaunchedEffect
                }
                res.status == 2 -> hint = "已扫码，请在手机上确认"
                res.status == 3 -> hint = "已确认，正在完成登录…"
                res.status == 1 -> hint = "用抖音 App 扫码，在手机上确认登录"
                res.status != 0 && res.status != 1 -> {
                    hint = "二维码已过期，正在刷新…"
                    qrUrl = null
                    expired = true
                }
            }
        }
        if (expired) request()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("扫码登录抖音", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = DText) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                when {
                    error != null -> Text(error ?: "", fontSize = 13.sp, color = DText2, textAlign = TextAlign.Center)
                    qrUrl == null -> CircularProgressIndicator(color = DAccent, modifier = Modifier.size(28.dp))
                    else -> AsyncImage(
                        model = qrUrl,
                        contentDescription = "登录二维码",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(220.dp)
                    )
                }
                if (error == null) {
                    Text(hint, fontSize = 12.sp, color = DText2, modifier = Modifier.padding(top = 12.dp))
                } else {
                    Text(
                        "重试",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = DAccent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(DAccentWeak)
                            .clickable {
                                hint = "正在获取二维码…"
                                request()
                            }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                            .padding(top = 8.dp)
                    )
                }
            }
        },
        confirmButton = {
            Text(
                "关闭",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = DAccent,
                modifier = Modifier.clickable(onClick = onDismiss).padding(8.dp)
            )
        },
        containerColor = Color.White
    )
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