package cn.falimora.poetry.ui

import cn.falimora.poetry.core.algorithm.AssistMode
import cn.falimora.poetry.ui.recite.shouldShowIllustrationCaption
import cn.falimora.poetry.ui.recite.shouldShowIllustrationPreview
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

    @Test
    fun `preview only shows in FULL mode or when manually revealed`() {
        // 默认未主动点击时：仅 FULL 看着读展示配图，看首字 / 挖空练 / 遮住背均不展示
        assertTrue(shouldShowIllustrationPreview(AssistMode.FULL, manuallyRevealed = false))
        assertFalse(shouldShowIllustrationPreview(AssistMode.FIRST_CHAR, manuallyRevealed = false))
        assertFalse(shouldShowIllustrationPreview(AssistMode.CLOZE, manuallyRevealed = false))
        assertFalse(shouldShowIllustrationPreview(AssistMode.BLIND, manuallyRevealed = false))

        // 主动点击后：四种模式下均允许展示配图
        assertTrue(shouldShowIllustrationPreview(AssistMode.FULL, manuallyRevealed = true))
        assertTrue(shouldShowIllustrationPreview(AssistMode.FIRST_CHAR, manuallyRevealed = true))
        assertTrue(shouldShowIllustrationPreview(AssistMode.CLOZE, manuallyRevealed = true))
        assertTrue(shouldShowIllustrationPreview(AssistMode.BLIND, manuallyRevealed = true))
    }
}
