package dev.atomcode.mydouyinlite.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// 设计稿配色（源导航 v2）
val DBackground = Color(0xFFFFFFFF)
val DSurface = Color(0xFFF5F5F7)
val DSurface2 = Color(0xFFEDEDF0)
val DText = Color(0xFF141416)
val DText2 = Color(0xFF6E6E73)
val DText3 = Color(0xFF9A9AA0)
val DAccent = Color(0xFFFF2D55)
val DAccentWeak = Color(0x1AFF2D55)
val DLine = Color(0x12000000)

private val LightColors = lightColorScheme(
    primary = DAccent,
    onPrimary = Color.White,
    background = DBackground,
    onBackground = DText,
    surface = DSurface,
    onSurface = DText,
    surfaceVariant = DSurface2,
    onSurfaceVariant = DText2,
    outline = DLine
)

@Composable
fun MyDouyinLiteTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        content = content
    )
}