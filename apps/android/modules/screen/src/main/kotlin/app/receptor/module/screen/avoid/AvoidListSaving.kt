package app.receptor.module.screen.avoid

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal class AvoidListSaving(
    private val scope: CoroutineScope,
    private val isAsking: () -> Boolean,
    private val askFingerprint: (onSuccess: () -> Unit) -> Unit,
    private val write: suspend (Set<String>) -> Boolean,
    private val onSaved: () -> Unit,
) {
    enum class State { IDLE, SAVING, FAILED }

    var state by mutableStateOf(State.IDLE)
        private set

    fun save(chosen: Set<String>) {
        if (isAsking() || state == State.SAVING) return
        state = State.IDLE
        val confirmed = chosen.toSet()
        askFingerprint { writeList(confirmed) }
    }

    private fun writeList(confirmed: Set<String>) {
        state = State.SAVING
        scope.launch {
            val isSaved = write(confirmed)
            state = if (isSaved) State.IDLE else State.FAILED
            if (isSaved) onSaved()
        }
    }
}
