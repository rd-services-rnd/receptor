package receptor.core.gateway

object SignInConfirmationCheck {
    sealed interface Verdict {
        data class Grant(val granted: GatewaySignIn.Granted) : Verdict

        data class Refuse(val refusal: Refusal) : Verdict
    }

    enum class Refusal(val logEvent: String, val dropsSignIn: Boolean) {
        PAUSED("Gateway sign-in confirmation refused: Receptor is paused", dropsSignIn = false),
        NOT_THE_ONE_SHOWN("Gateway sign-in confirmation refused: the waiting confirmation is not the one shown", dropsSignIn = false),
        WINDOW_PASSED("Gateway sign-in confirmation refused: the sign-in window has passed", dropsSignIn = true),
    }

    fun check(stored: GatewaySignIn, shown: GatewaySignIn.Confirming, nowMs: Long, isPaused: Boolean): Verdict {
        if (isPaused) return Verdict.Refuse(Refusal.PAUSED)
        if (stored != shown) return Verdict.Refuse(Refusal.NOT_THE_ONE_SHOWN)
        if (!shown.isCurrentAt(nowMs)) return Verdict.Refuse(Refusal.WINDOW_PASSED)
        return Verdict.Grant(shown.toGranted())
    }
}
