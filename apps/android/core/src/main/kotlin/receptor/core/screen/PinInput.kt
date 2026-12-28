package receptor.core.screen

object PinInput {
    internal const val MIN_DIGITS = 4
    internal const val MAX_DIGITS = 16

    fun isValid(pin: String): Boolean = pin.length in MIN_DIGITS..MAX_DIGITS && pin.all { it.isDigit() }

    fun filterAndLimitDigits(text: String): String = text.filter { it.isDigit() }.take(MAX_DIGITS)
}
