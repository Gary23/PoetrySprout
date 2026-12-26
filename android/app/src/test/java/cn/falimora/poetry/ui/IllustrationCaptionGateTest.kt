package cn.falimora.poetry.ui

import cn.falimora.poetry.core.algorithm.AssistMode
import cn.falimora.poetry.ui.recite.shouldShowIllustrationCaption
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IllustrationCaptionGateTest {

    private val sampleCompletion = ReciteCompletionState(
        poemId = "poem_1",
        poemTitle = "池上",
        actionType = CompletionActionType.REVIEW_PERFECT,
        headline = "今天背得真棒！",
        subline = "已安排巩固复习"
    )

    @Test
    fun `caption only shows in FULL mode or after round completion`() {
        // 未通关结算时：仅 FULL 看着读允许展示图外字幕
        assertTrue(shouldShowIllustrationCaption(AssistMode.FULL, null))
        assertFalse(shouldShowIllustrationCaption(AssistMode.FIRST_CHAR, null))
        assertFalse(shouldShowIllustrationCaption(AssistMode.CLOZE, null))
        assertFalse(shouldShowIllustrationCaption(AssistMode.BLIND, null))

        // 通关结算后：四种模式下均允许赏析查看字幕
        assertTrue(shouldShowIllustrationCaption(AssistMode.FULL, sampleCompletion))
        assertTrue(shouldShowIllustrationCaption(AssistMode.FIRST_CHAR, sampleCompletion))
        assertTrue(shouldShowIllustrationCaption(AssistMode.CLOZE, sampleCompletion))
        assertTrue(shouldShowIllustrationCaption(AssistMode.BLIND, sampleCompletion))
    }
}
