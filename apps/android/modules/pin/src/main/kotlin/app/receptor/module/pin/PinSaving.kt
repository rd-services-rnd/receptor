package app.receptor.module.pin

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import receptor.core.screen.SavedPin

internal class PinSaving(
    private val form: PinForm,
    private val readChoice: () -> PinChoice,
    private val isAsking: () -> Boolean,
    private val askFingerprint: (onSuccess: () -> Unit) -> Unit,
    private val write: (PinChoice, SavedPin?) -> Boolean,
    private val onSaved: () -> Unit,
) {
    private class Attempt

    private var current: Attempt? = null

    var problem by mutableStateOf<PinProblem?>(null)
        private set

    fun save() {
        if (isAsking()) return
        problem = form.findProblem(readChoice().label)
        if (problem != null) return
        val attempt = Attempt()
        current = attempt
        askFingerprint { if (current === attempt) writeForm() }
    }

    fun end() {
        current = null
        form.clear()
        problem = null
    }

    fun onEdited() {
        problem = null
    }

    fun onLabelLeft() = showProblemUnlessAsking(form.findProblem(readChoice().label).takeIf { it == PinProblem.LABEL })

    fun onFirstLeft() = showProblemUnlessAsking(form.findProblemAfterLeavingFirst())

    fun onSecondLeft() = showProblemUnlessAsking(form.findProblemAfterLeavingSecond())

    private fun showProblemUnlessAsking(found: PinProblem?) {
        if (found != null && !isAsking()) problem = found
    }

    private fun writeForm() {
        current = null
        val choice = readChoice()
        problem = form.findProblem(choice.label)
        if (problem != null) return
        if (!write(choice.copy(label = choice.label.trim()), form.findNewPin())) {
            problem = PinProblem.NOT_SAVED
            return
        }
        end()
        onSaved()
    }
}
