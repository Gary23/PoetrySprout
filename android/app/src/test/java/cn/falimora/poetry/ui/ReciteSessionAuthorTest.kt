package cn.falimora.poetry.ui

import cn.falimora.poetry.core.algorithm.AssistMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReciteSessionAuthorTest {
    @Test
    fun freshSessionMasksBodyAndAuthor() {
        val session = ReciteSessionState(poemId = "new-poem")
        assertEquals(AssistMode.BLIND, session.assistMode)
        assertFalse(session.isAuthorVisible)
        assertEquals(0, session.peekCount)
    }

    @Test
    fun nonBlindModesShowAuthorWithoutIncreasingPeekCount() {
        val fresh = ReciteSessionState(poemId = "p1")
        for (mode in listOf(AssistMode.FULL, AssistMode.FIRST_CHAR, AssistMode.CLOZE)) {
            val switched = fresh.changeAssistMode(mode)
            assertTrue("mode $mode should show author", switched.isAuthorVisible)
            assertEquals(0, switched.peekCount)
            assertFalse(switched.didRevealAuthor)
            // 切回遮住背时恢复遮挡且不增加偷看次数
            val backToBlind = switched.changeAssistMode(AssistMode.BLIND)
            assertFalse(backToBlind.isAuthorVisible)
            assertEquals(0, backToBlind.peekCount)
        }
    }

    @Test
    fun maskingAuthorAgainDoesNotEraseTheHint() {
        val revealed = ReciteSessionState(revealedChars = setOf(0 to 1)).revealAuthor()
        assertTrue(revealed.isAuthorVisible)
        val masked = revealed.changeAssistMode(AssistMode.FULL).changeAssistMode(AssistMode.BLIND)
        assertFalse(masked.isAuthorVisible)
        assertEquals(2, masked.peekCount)
        assertEquals(2, masked.revealAuthor().peekCount)
    }
}
