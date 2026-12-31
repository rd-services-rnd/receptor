package app.receptor.broker.remote

import androidx.annotation.StringRes
import app.receptor.broker.R
import receptor.core.gateway.GatewaySignIn
import receptor.core.gateway.SignInConfirmationCheck
import receptor.core.remote.EnrolLinkCheck

internal object GatewaySignInNotice {
    @StringRes
    fun findExpired(state: GatewaySignIn, nowMs: Long): Int? =
        if (state is GatewaySignIn.Confirming && nowMs >= state.endsAtMs) R.string.connect_gateway_sign_in_expired else null

    @StringRes
    fun link(reason: EnrolLinkCheck.Refusal, state: GatewaySignIn, nowMs: Long): Int {
        if (reason != EnrolLinkCheck.Refusal.NO_SIGN_IN_WITHIN_WINDOW) return R.string.connect_gateway_sign_in_refused
        val startedAtMs = when (state) {
            is GatewaySignIn.Started -> state.startedAtMs
            is GatewaySignIn.Confirming -> state.startedAtMs
            GatewaySignIn.None, is GatewaySignIn.Granted -> return R.string.connect_gateway_sign_in_refused
        }
        return windowNotice(startedAtMs, nowMs)
    }

    @StringRes
    fun confirmation(reason: SignInConfirmationCheck.Refusal, state: GatewaySignIn.Confirming, nowMs: Long): Int =
        if (reason == SignInConfirmationCheck.Refusal.WINDOW_PASSED) windowNotice(state.startedAtMs, nowMs)
        else R.string.connect_gateway_sign_in_refused

    @StringRes
    private fun windowNotice(startedAtMs: Long, nowMs: Long): Int =
        if (nowMs >= startedAtMs) R.string.connect_gateway_sign_in_expired
        else R.string.connect_gateway_sign_in_refused
}
