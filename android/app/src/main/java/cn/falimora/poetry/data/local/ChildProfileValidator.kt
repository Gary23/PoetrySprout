package cn.falimora.poetry.data.local

sealed class NicknameValidation {
    data class Valid(val normalized: String) : NicknameValidation()
    data class Invalid(val errorMessage: String) : NicknameValidation()
}

object ChildProfileValidator {
    const val MAX_CODE_POINTS = 16
    private val CONTROL_CHARS_REGEX = Regex("\\p{Cc}+")

    fun validate(raw: String): NicknameValidation {
        val cleaned = raw.replace(CONTROL_CHARS_REGEX, "").trim()
        if (cleaned.isEmpty()) {
            return NicknameValidation.Invalid("请输入孩子名称")
        }
        val len = cleaned.codePointCount(0, cleaned.length)
        if (len > MAX_CODE_POINTS) {
            return NicknameValidation.Invalid("孩子名称最多 $MAX_CODE_POINTS 个字")
        }
        return NicknameValidation.Valid(cleaned)
    }
}
