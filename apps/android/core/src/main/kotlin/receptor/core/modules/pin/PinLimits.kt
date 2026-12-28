package receptor.core.modules.pin

import receptor.core.modules.ModuleDeclarationLimits
import receptor.core.screen.PinInput

object PinLimits {
    const val PLACE_TTL_MS = 30_000L
    const val PLACE_MAX_CHARS = 64
    const val LABEL_MAX_CODE_POINTS = ModuleDeclarationLimits.MAX_TITLE_CODE_POINTS
    const val MAX_SAVED_PINS = 128
    const val MIN_DIGITS = PinInput.MIN_DIGITS
    const val MAX_DIGITS = PinInput.MAX_DIGITS
    val digits = '0'..'9'

    fun isLabelValid(label: String): Boolean =
        label.isNotBlank() && label.codePointCount(0, label.length) <= LABEL_MAX_CODE_POINTS &&
            ModuleDeclarationLimits.displayTextPattern.matches(label) && Charsets.UTF_8.newEncoder().canEncode(label)

    internal fun requirePlace(place: String) {
        require(place.length in 1..PLACE_MAX_CHARS && place.all { it in 'a'..'z' || it in 'A'..'Z' || it in digits || it == '-' || it == '_' })
    }
}
