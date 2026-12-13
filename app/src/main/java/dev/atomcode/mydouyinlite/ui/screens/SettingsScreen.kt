package dev.atomcode.mydouyinlite.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import dev.atomcode.mydouyinlite.ui.theme.DBackground
import dev.atomcode.mydouyinlite.ui.theme.DSurface
import dev.atomcode.mydouyinlite.ui.theme.DText
import dev.atomcode.mydouyinlite.ui.theme.DText2
import dev.atomcode.mydouyinlite.ui.theme.DText3

/**
 * 设置页：核心运行状态 + 关于信息。
 */
@Composable
fun SettingsScreen(repo: CoreRepository) {
    val coreState by CoreManager.state.collectAsState()

    Column(
        modifier = Modifier.fillMaxSize().background(DBackground).padding(horizontal = 18.dp)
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