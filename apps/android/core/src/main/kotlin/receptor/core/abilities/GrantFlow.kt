package receptor.core.abilities

sealed interface GrantFlow {
    data object Idle : GrantFlow
    data class Started(val grantedAtStart: Int, val resumesAtStart: Int, val waitsForShellReport: Boolean) : GrantFlow

    enum class Outcome { WAIT, SAVE_CHOICE_ON, REFRESH_SCREENS, GIVE_UP }

    fun toStarted(grantedNow: Int, resumesNow: Int, waitsForShellReport: Boolean = false): GrantFlow = when (this) {
        Idle -> Started(grantedNow, resumesNow, waitsForShellReport)
        is Started -> this
    }

    fun toOutcome(grantedNow: Int, isChosen: Boolean, resumesNow: Int): Outcome = when {
        this !is Started -> Outcome.WAIT
        grantedNow > grantedAtStart -> if (isChosen) Outcome.REFRESH_SCREENS else Outcome.SAVE_CHOICE_ON
        resumesNow > resumesAtStart && !waitsForShellReport -> Outcome.GIVE_UP
        else -> Outcome.WAIT
    }
}
