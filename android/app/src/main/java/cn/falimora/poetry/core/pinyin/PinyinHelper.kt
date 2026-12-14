package cn.falimora.poetry.core.pinyin

import cn.falimora.poetry.data.local.PresetPoem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 离线古诗注音与多音字候选引擎：
 * 启动时自动从内置 155 首校对词库索引常用古诗字音，并内置高频古诗多音字候选表供家长一键点选校正
 */
object PinyinHelper {

    @Volatile
    private var charToDefaultPinyin: Map<Char, String> = emptyMap()

    private val _indexReady = MutableStateFlow(false)
    val indexReady: StateFlow<Boolean> = _indexReady.asStateFlow()

    val polyphoneCandidates: Map<Char, List<String>> = mapOf(
        '行' to listOf("xíng", "háng"),
        '长' to listOf("cháng", "zhǎng"),
        '少' to listOf("shǎo", "shào"),
        '重' to listOf("chóng", "zhòng"),
        '更' to listOf("gèng", "gēng"),
        '处' to listOf("chù", "chǔ"),
        '还' to listOf("huán", "hái"),
        '见' to listOf("jiàn", "xiàn"),
        '曲' to listOf("qū", "qǔ"),
        '朝' to listOf("zhāo", "cháo"),
        '将' to listOf("jiāng", "jiàng"),
        '骑' to listOf("qí", "jì"),
        '为' to listOf("wèi", "wéi"),
        '看' to listOf("kàn", "kān"),
        '只' to listOf("zhǐ", "zhī"),
        '数' to listOf("shù", "shǔ"),
        '间' to listOf("jiān", "jiàn"),
        '笼' to listOf("lóng", "lǒng"),
        '单' to listOf("dān", "chán"),
        '燕' to listOf("yàn", "yān"),
        '塞' to listOf("sài", "sāi", "sè"),
        '应' to listOf("yīng", "yìng"),
        '觉' to listOf("jué", "jiào"),
        '发' to listOf("fā", "fà"),
        '荷' to listOf("hé", "hè"),
        '挑' to listOf("tiǎo", "tiāo"),
        '泊' to listOf("bó", "pō"),
        '了' to listOf("liǎo", "le"),
        '散' to listOf("sàn", "sǎn"),
        '难' to listOf("nán", "nàn"),
        '空' to listOf("kōng", "kòng"),
        '乐' to listOf("lè", "yuè"),
        '降' to listOf("jiàng", "xiáng"),
        '横' to listOf("héng", "hèng"),
        '斜' to listOf("xié", "xiá"),
        '当' to listOf("dāng", "dàng"),
        '没' to listOf("méi", "mò"),
        '亡' to listOf("wáng", "wú"),
        '景' to listOf("jǐng", "yǐng")
    )

    private val punctSet = setOf('，', '。', '！', '？', '、', '；', '：', '“', '”', '‘', '’', '（', '）', '《', '》', '·', ' ')

    fun indexFromPresets(presets: List<PresetPoem>) {
        if (charToDefaultPinyin.isNotEmpty()) {
            _indexReady.value = true
            return
        }
        val built = HashMap<Char, String>(2048)
        for (poem in presets) {
            poem.contentLines.forEachIndexed { li, line ->
                val pys = poem.pinyinLines.getOrNull(li) ?: return@forEachIndexed
                line.forEachIndexed { ci, ch ->
                    val py = pys.getOrNull(ci).orEmpty()
                    if (py.isNotBlank() && !built.containsKey(ch)) {
                        built[ch] = py
                    }
                }
            }
        }
        charToDefaultPinyin = built
        _indexReady.value = true
    }

    fun isPunctuation(ch: Char): Boolean = ch in punctSet

    fun annotateLines(lines: List<String>): List<List<String>> {
        return lines.map { line ->
            line.map { ch ->
                if (isPunctuation(ch)) "" else charToDefaultPinyin[ch]
                    ?: polyphoneCandidates[ch]?.firstOrNull()
                    ?: ""
            }
        }
    }

    fun getCandidates(ch: Char): List<String>? = polyphoneCandidates[ch]
}
