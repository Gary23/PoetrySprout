package cn.falimora.poetry.ui.components

import androidx.annotation.DrawableRes
import cn.falimora.poetry.R
import cn.falimora.poetry.core.algorithm.ActiveSubPhase
import cn.falimora.poetry.core.algorithm.FsrsParams
import cn.falimora.poetry.core.algorithm.PoemStatus
import cn.falimora.poetry.core.algorithm.ScheduleState

enum class NezhaCardTone {
    DEFAULT,
    WARM,
    JADE,
    CLOUD
}

enum class GrowthRankUi(
    val displayName: String,
    val isTiered: Boolean,
    @DrawableRes val iconRes: Int,
    val tone: NezhaCardTone,
    val meaning: String,
    val ruleDescription: String
) {
    LEARNING(
        displayName = "陈塘初识",
        isTiered = false,
        iconRes = R.drawable.ic_rank_learning,
        tone = NezhaCardTone.DEFAULT,
        meaning = "初遇诗卷，先跟着读熟、理清字音与诗意。",
        ruleDescription = "新加入书架尚未独立背出的古诗处于「陈塘初识」；首次独立背出后将点亮「一阶·灵珠初醒」。"
    ),
    TIER_1(
        displayName = "一阶·灵珠初醒",
        isTiered = true,
        iconRes = R.drawable.ic_rank_tier1,
        tone = NezhaCardTone.DEFAULT,
        meaning = "刚能独立背出，灵珠初醒，需要趁热巩固。",
        ruleDescription = "未毕业且记忆稳定性 S < 4 天。按节奏完成早晚或次日巩固，记忆很快就会扎根。"
    ),
    TIER_2(
        displayName = "二阶·混天绫舞",
        isTiered = true,
        iconRes = R.drawable.ic_rank_tier2,
        tone = NezhaCardTone.WARM,
        meaning = "越背越顺，如混天绫随风舒展。",
        ruleDescription = "未毕业且记忆稳定性 4 ≤ S < 15 天。间隔逐步拉长，每次回想都在加固记忆。"
    ),
    TIER_3(
        displayName = "三阶·乾坤圈成",
        isTiered = true,
        iconRes = R.drawable.ic_rank_tier3,
        tone = NezhaCardTone.DEFAULT,
        meaning = "结构清晰，乾坤圈成，记忆稳稳落袋。",
        ruleDescription = "未毕业且记忆稳定性 15 ≤ S < 40 天。已进入中期记忆巩固阶段。"
    ),
    TIER_4(
        displayName = "四阶·风火轮行",
        isTiered = true,
        iconRes = R.drawable.ic_rank_tier4,
        tone = NezhaCardTone.WARM,
        meaning = "朗朗上口，踏上风火轮，距圆满只差一步。",
        ruleDescription = "未毕业且记忆稳定性 40 ≤ S < 90 天。只需偶尔回顾就能保持长久清晰。"
    ),
    TIER_5(
        displayName = "五阶·莲花重生",
        isTiered = true,
        iconRes = R.drawable.ic_rank_tier5,
        tone = NezhaCardTone.JADE,
        meaning = "烂熟于心，莲花重生，达到最高成长等阶！",
        ruleDescription = "记忆稳定性 S ≥ 90 天或已有毕业记录。达到最高阶后仍会按科学记忆规律偶尔回来长期复习保鲜。"
    ),
    RECOVER(
        displayName = "莲心复燃",
        isTiered = false,
        iconRes = R.drawable.ic_rank_recover,
        tone = NezhaCardTone.WARM,
        meaning = "偶有遗忘不要紧，重新跟读，莲心火苗很快复燃。",
        ruleDescription = "复习时感到遗忘会进入「莲心复燃」唤醒阶段；已毕业诗进入唤醒时会保留「五阶·莲花重生」记录，唤醒完成后自动恢复。"
    ),
    PAUSED(
        displayName = "云中小憩",
        isTiered = false,
        iconRes = R.drawable.ic_rank_paused,
        tone = NezhaCardTone.CLOUD,
        meaning = "暂歇云端，不安排每日复习，随时可以恢复。",
        ruleDescription = "家长暂停排期后的古诗处于「云中小憩」，保留原有记忆进度与等阶，恢复排期后自动回到原状态。"
    );

    companion object {
        val TIER_ORDER: List<GrowthRankUi> = listOf(TIER_1, TIER_2, TIER_3, TIER_4, TIER_5)
        val STATE_ORDER: List<GrowthRankUi> = listOf(LEARNING, RECOVER, PAUSED)
        val FILTER_ORDER: List<GrowthRankUi> = TIER_ORDER + STATE_ORDER

        fun resolve(state: ScheduleState): GrowthRankUi = when {
            state.status == PoemStatus.PAUSED -> PAUSED
            state.status == PoemStatus.LEARNING -> LEARNING
            state.subPhase == ActiveSubPhase.RECOVER -> RECOVER
            state.stability >= FsrsParams.GRADUATION_S || state.graduatedAtMs != null -> TIER_5
            state.stability >= 40.0 -> TIER_4
            state.stability >= 15.0 -> TIER_3
            state.stability >= 4.0 -> TIER_2
            else -> TIER_1
        }
    }
}
