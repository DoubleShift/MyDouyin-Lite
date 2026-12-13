package dev.atomcode.mydouyinlite.ui.screens

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.atomcode.mydouyinlite.data.CoreRepository
import dev.atomcode.mydouyinlite.ui.theme.DAccent
import dev.atomcode.mydouyinlite.ui.theme.DText
import dev.atomcode.mydouyinlite.ui.theme.DText2
import dev.atomcode.mydouyinlite.ui.theme.DText3
import kotlinx.coroutines.delay

// 抖音网页版登录页在桌面浏览器下才有完整的扫码/验证码登录
private const val LOGIN_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"

// 未登录时这两个地址都会直接弹出登录框；主地址打不开可以换备用
private val LOGIN_URLS = listOf(
    "https://creator.douyin.com/",
    "https://www.douyin.com/user/self"
)

private val SESSION_COOKIE = Regex("(?:^|;\\s*)(sessionid|sessionid_ss|sid_tt)=([^;\\s]+)")

/**
 * 登录页：内嵌 WebView 加载抖音官方登录页（登录页自己处理签名和风控），
 * 这里只负责盯着 Cookie——出现登录会话就交给核心保存。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginWebViewScreen(
    repo: CoreRepository,
    onClose: () -> Unit,
    onLoggedIn: () -> Unit
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var urlIndex by remember { mutableStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    BackHandler(onBack = onClose)

    // 每 2 秒看一眼 Cookie，出现会话即登录成功
    LaunchedEffect(webView) {
        if (webView == null) return@LaunchedEffect
        while (true) {
            delay(2000)
            if (!saving) {
                val cookie = runCatching { CookieManager.getInstance().getCookie("https://www.douyin.com") }
                    .getOrNull().orEmpty()
                val m = SESSION_COOKIE.find(cookie)
                if (m != null && m.groupValues[2].isNotBlank()) {
                    saving = true
                    val res = runCatching { repo.dySaveCookies(cookie) }
                    res.onSuccess { onLoggedIn() }
                        .onFailure {
                            error = it.message ?: "保存登录信息失败"
                            saving = false
                        }
                    return@LaunchedEffect
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { webView?.destroy(); webView = null }
    }

    Column(modifier = Modifier.fillMaxSize().background(Color.White).statusBarsPadding()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(36.dp).clip(CircleShape).background(Color(0xFFF5F5F7))
                    .clickable(onClick = onClose)
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = DText2, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.padding(start = 10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("登录抖音", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = DText)
                Text(
                    error ?: "扫码或用手机号验证码登录，登录后自动返回",
                    fontSize = 11.sp,
                    color = if (error != null) DAccent else DText3,
                    maxLines = 1
                )
            }
            if (urlIndex < LOGIN_URLS.lastIndex) {
                Text(
                    "换个页面",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = DAccent,
                    modifier = Modifier.clickable {
                        urlIndex += 1
                        webView?.loadUrl(LOGIN_URLS[urlIndex])
                    }.padding(8.dp)
                )
            }
        }

        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.userAgentString = LOGIN_UA
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    // 桌面版登录页约 980px 宽，先整体缩小到一屏，再由用户双指放大
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    setInitialScale(42)
                    webViewClient = WebViewClient()
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webView = this
                    loadUrl(LOGIN_URLS[urlIndex])
                }
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}
