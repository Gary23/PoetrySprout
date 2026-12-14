package cn.falimora.poetry.data.local

import android.content.Context
import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import com.google.gson.Gson

@Keep
data class PresetCatalogPayload(
    val catalog: String,
    val version: String,
    val total: Int,
    val part1Count: Int,
    val part2Count: Int,
    val textbook113Count: Int,
    val poems: List<PresetPoem>
)

@Keep
@Immutable
data class PresetPoem(
    val presetCode: String,
    val order: Int,
    val part: String,
    val inTextbook113: Boolean,
    val title: String,
    val dynasty: String,
    val author: String,
    val contentLines: List<String>,
    val pinyinLines: List<List<String>>,
    val translation: String,
    val tags: List<String>
)

@Immutable
data class IndexedPresetPoem(
    val poem: PresetPoem,
    val searchKey: String
)

object PresetCatalogLoader {
    @Volatile
    private var cached: PresetCatalogPayload? = null

    @Volatile
    private var cachedIndexed: List<IndexedPresetPoem>? = null

    fun load(context: Context): PresetCatalogPayload {
        return cached ?: synchronized(this) {
            cached ?: context.assets.open("poems-dbj-75-80.json").bufferedReader().use { reader ->
                Gson().fromJson(reader, PresetCatalogPayload::class.java)
            }.also { cached = it }
        }
    }

    fun loadIndexed(context: Context): List<IndexedPresetPoem> {
        return cachedIndexed ?: synchronized(this) {
            cachedIndexed ?: load(context).poems.map { poem ->
                IndexedPresetPoem(
                    poem = poem,
                    searchKey = "${poem.title}\u0000${poem.author}\u0000${poem.contentLines.joinToString("")}".lowercase()
                )
            }.also { cachedIndexed = it }
        }
    }
}
