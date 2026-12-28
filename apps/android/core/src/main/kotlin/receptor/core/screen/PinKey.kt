package receptor.core.screen

data class PinKey(val resourceId: String?, val label: String?) {
    private val trimmedLabel = label?.trim().orEmpty()

    fun matchesLockDigit(digit: Char): Boolean {
        val id = resourceId.orEmpty()
        return id.endsWith(":id/key$digit") || id.endsWith(":id/digit_text") && trimmedLabel == "$digit" ||
            (trimmedLabel.length <= 6 && trimmedLabel.firstOrNull() == digit && (trimmedLabel.length == 1 || !trimmedLabel[1].isDigit()))
    }

    fun matchesAppDigit(digit: Char): Boolean = trimmedLabel == "$digit" ||
        (trimmedLabel.length in 2..6 && trimmedLabel[0] == digit && !trimmedLabel[1].isDigit() && trimmedLabel[1].isWhitespace())
}
