package dev.atomcode.mydouyinlite.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class HistoryItem(
    val id: String = "",
    val title: String = "",
    val author: String = "",
    val cover: String = "",
    val durMs: Long = 0,
    val at: Long = 0
)

/**
 * 本地观看历史：filesDir/history.json，最多 100 条，新的在前。
 */
class HistoryStore(context: Context) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val file = File(context.filesDir, "history.json")

    suspend fun list(): List<HistoryItem> = withContext(Dispatchers.IO) {
        runCatching {
            json.decodeFromString<List<HistoryItem>>(file.readText())
        }.getOrDefault(emptyList())
    }

    suspend fun add(item: HistoryItem) = withContext(Dispatchers.IO) {
        if (item.id.isBlank()) return@withContext
        val existing = runCatching {
            json.decodeFromString<List<HistoryItem>>(file.readText())
        }.getOrDefault(emptyList())
        val next = listOf(item) + existing.filterNot { it.id == item.id }
        runCatching { file.writeText(json.encodeToString(next.take(100))) }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        runCatching { file.writeText("[]") }
    }
}