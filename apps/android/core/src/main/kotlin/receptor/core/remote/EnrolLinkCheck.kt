package receptor.core.remote

import receptor.core.gateway.GatewayEnrolLink
import receptor.core.gateway.GatewaySignIn

object EnrolLinkCheck {
    sealed interface Verdict {
        data class Confirm(val confirming: GatewaySignIn.Confirming) : Verdict

        data class Refuse(val refusal: Refusal) : Verdict
    }

    enum class Refusal(val logEvent: String) {
        NO_SIGN_IN_WITHIN_WINDOW("Gateway sign-in link refused: no sign-in started within the window"),
        CONFIRMATION_ALREADY_WAITING("Gateway sign-in link refused: a confirmation is already waiting"),
        NO_KEY_BUILT_IN("Gateway sign-in link refused: no relay key built in"),
        KEY_UNREADABLE("Gateway sign-in link refused: built-in relay key unreadable"),
        NO_VERIFIER("Gateway sign-in link refused: no P-256 verifier on this phone"),
        BAD_SIGNATURE("Gateway sign-in link refused: signature does not verify"),
    }

    fun check(signIn: GatewaySignIn, link: GatewayEnrolLink, nowMs: Long, key: RelayNarrowKey): Verdict {
        if (signIn is GatewaySignIn.Confirming && signIn.isCurrentAt(nowMs)) return Verdict.Refuse(Refusal.CONFIRMATION_ALREADY_WAITING)
        val started = (signIn as? GatewaySignIn.Started)?.takeIf { it.isCurrentAt(nowMs) } ?: return Verdict.Refuse(Refusal.NO_SIGN_IN_WITHIN_WINDOW)
        val builtIn = when (key) {
            RelayNarrowKey.NotBuiltIn -> return Verdict.Refuse(Refusal.NO_KEY_BUILT_IN)
            RelayNarrowKey.Unreadable -> return Verdict.Refuse(Refusal.KEY_UNREADABLE)
            RelayNarrowKey.NoVerifier -> return Verdict.Refuse(Refusal.NO_VERIFIER)
            is RelayNarrowKey.BuiltIn -> key
        }
        val statement = EnrolStatement.build(GatewaySignIn.buildChallenge(started.verifier), link.grant, link.account)
        if (!builtIn.isSignedBy(statement, link.signature)) return Verdict.Refuse(Refusal.BAD_SIGNATURE)
        return Verdict.Confirm(GatewaySignIn.Confirming(link.grant, started.verifier, link.account, started.startedAtMs, receivedAtMs = nowMs))
    }
}
