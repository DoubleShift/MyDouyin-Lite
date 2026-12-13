package dev.atomcode.mydouyinlite.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.atomcode.mydouyinlite.data.CoreRepository
import dev.atomcode.mydouyinlite.data.model.DyVideo
import dev.atomcode.mydouyinlite.ui.theme.DAccent
import dev.atomcode.mydouyinlite.ui.theme.DBackground
import dev.atomcode.mydouyinlite.ui.theme.DText
import dev.atomcode.mydouyinlite.ui.theme.DText2
import dev.atomcode.mydouyinlite.ui.theme.DText3

/**
 * 源导航页（设计稿 v2）：8 个视频源磁贴网格。
 * 只有抖音已接入；其余源置灰不可点。
 */
private data class SourceTile(
    val name: String,
    val tileColor: Color,
    val glyph: String = "",
    val available: Boolean = false
)

private val sourceTiles = listOf(
    SourceTile("抖音", Color(0xFF000000), available = true),
    SourceTile("红果短剧", Color(0xFFFF5E3A)),
    SourceTile("TikTok", Color(0xFF111111), glyph = "d"),
    SourceTile("哔哩哔哩", Color(0xFFFB7299)),
    SourceTile("YouTube", Color(0xFFFF0033)),
    SourceTile("人人视频", Color(0xFF17181C), glyph = "RR"),
    SourceTile("TVBox 影视", Color(0xFF6C5CE7), glyph = "TV"),
    SourceTile("聚合直播", Color(0xFF1C1C1E))
)

@Composable
fun LauncherScreen(
    onOpenSource: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().background(DBackground)) {
        Spacer(Modifier.height(14.dp))
        Text(
            "视频源",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = DText,
            modifier = Modifier.padding(horizontal = 18.dp)
        )
        Spacer(Modifier.height(14.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            contentPadding = PaddingValues(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(sourceTiles) { tile ->
                SourceTileItem(tile) {
                    if (tile.available) onOpenSource(tile.name)
                }
            }
        }
    }
}

@Composable
private fun SourceTileItem(tile: SourceTile, onClick: () -> Unit) {
    val alpha = if (tile.available) 1f else 0.45f
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .then(if (tile.available) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 2.dp)
    ) {
        Box {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(tile.tileColor.copy(alpha = alpha))
            ) {
                if (tile.glyph.isNotEmpty()) {
                    Text(
                        tile.glyph,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White.copy(alpha = alpha),
                        letterSpacing = (-1).sp
                    )
                } else {
                    Text(
                        "\u266A",
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White.copy(alpha = alpha)
                    )
                }
            }
            if (tile.available) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(DAccent)
                )
            }
        }
        Text(
            tile.name,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = if (tile.available) DText2 else DText3,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(70.dp)
        )
    }
}