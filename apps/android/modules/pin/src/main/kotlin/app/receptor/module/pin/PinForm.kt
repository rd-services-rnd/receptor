package app.receptor.module.pin

import receptor.core.modules.pin.PinLimits
import receptor.core.screen.SavedPin

internal interface TypedDigits {
    val text: CharSequence
    fun clear()
}

internal enum class PinProblem { LABEL, DIGITS, MISMATCH, NOT_SAVED }

internal data class PinChoice(val label: String, val ask: Boolean)

internal class PinForm(private val hasSavedPin: Boolean, private val first: TypedDigits, private val second: TypedDigits) {
    private val keepsSavedPin get() = hasSavedPin && first.text.isEmpty() && second.text.isEmpty()

    fun findProblem(label: String): PinProblem? =
        if (!PinLimits.isLabelValid(label.trim())) PinProblem.LABEL else findDigitsProblem()

    fun findProblemAfterLeavingFirst(): PinProblem? =
        PinProblem.DIGITS.takeIf { first.text.isNotEmpty() && SavedPin.find(first.text) == null }

    fun findProblemAfterLeavingSecond(): PinProblem? = if (second.text.isEmpty()) null else findDigitsProblem()

    fun findNewPin(): SavedPin? = SavedPin.find(first.text)

    fun clear() {
        first.clear()
        second.clear()
    }

    private fun findDigitsProblem(): PinProblem? = when {
        keepsSavedPin -> null
        SavedPin.find(first.text) == null -> PinProblem.DIGITS
        !first.text.contentEquals(second.text) -> PinProblem.MISMATCH
        else -> null
    }
}
