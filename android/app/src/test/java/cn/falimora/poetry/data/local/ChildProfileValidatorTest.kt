package cn.falimora.poetry.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChildProfileValidatorTest {
    @Test
    fun `trims whitespace and rejects empty or control-only input`() {
        assertEquals(NicknameValidation.Valid("小哪吒"), ChildProfileValidator.validate("  小哪吒 \n\t "))
        assertTrue(ChildProfileValidator.validate("   ") is NicknameValidation.Invalid)
        assertTrue(ChildProfileValidator.validate("\u0000\r\n\t") is NicknameValidation.Invalid)
    }

    @Test
    fun `strips NUL and control characters while keeping valid text`() {
        assertEquals(NicknameValidation.Valid("小敖丙"), ChildProfileValidator.validate("小\u0000敖\u0007丙"))
    }

    @Test
    fun `enforces 16 unicode code point limit including emoji`() {
        val exactly16 = "一二三四五六七八九十甲乙丙丁戊己"
        assertEquals(NicknameValidation.Valid(exactly16), ChildProfileValidator.validate(exactly16))

        val emoji16 = "😀一二三四五六七八九十甲乙丙丁戊"
        assertEquals(16, emoji16.codePointCount(0, emoji16.length))
        assertEquals(NicknameValidation.Valid(emoji16), ChildProfileValidator.validate(emoji16))

        val over17 = "一二三四五六七八九十甲乙丙丁戊己庚"
        assertTrue(ChildProfileValidator.validate(over17) is NicknameValidation.Invalid)
    }
}
