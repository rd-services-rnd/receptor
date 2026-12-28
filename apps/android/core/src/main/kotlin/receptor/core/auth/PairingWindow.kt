package receptor.core.auth

import receptor.core.Clock

class PairingWindow(private val clock: Clock) {

    private sealed interface State {
        data object Closed : State
        class Held(val holders: Int) : State
        class OpenUntil(val atMs: Long) : State
    }

    private var state: State = State.Closed

    @Synchronized fun hold() {
        state = when (val current = state) {
            is State.Held -> State.Held(current.holders + 1)
            State.Closed, is State.OpenUntil -> State.Held(1)
        }
    }

    @Synchronized fun release() {
        val current = state as? State.Held ?: return
        state = if (current.holders > 1) State.Held(current.holders - 1) else State.OpenUntil(clock.now() + GRACE_MS)
    }

    @Synchronized fun closeUnlessHeld() {
        if (state is State.OpenUntil) state = State.Closed
    }

    @Synchronized fun isOpen(): Boolean = when (val current = state) {
        State.Closed -> false
        is State.Held -> true
        is State.OpenUntil -> clock.now() < current.atMs
    }

    companion object {
        const val GRACE_MS = 5 * 60_000L
    }
}
