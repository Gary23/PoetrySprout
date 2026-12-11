package cn.falimora.poetry.data.local

import android.content.Context
import com.google.gson.Gson

data class PresetCatalogPayload(
    val catalog: String,
    val version: String,
    val total: Int,
    val part1Count: Int,
    val part2Count: Int,
    val textbook113Count: Int,
    val poems: List<PresetPoem>
)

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

object PresetCatalogLoader {
    @Volatile
    private var cached: PresetCatalogPayload? = null

    fun load(context: Context): PresetCatalogPayload {
        return cached ?: synchronized(this) {
            cached ?: context.assets.open("poems-dbj-75-80.json").bufferedReader().use { reader ->
                Gson().fromJson(reader, PresetCatalogPayload::class.java)
            }.also { cached = it }
        }
    }
}
