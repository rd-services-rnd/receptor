package app.receptor.broker.ui.screens.settings

import android.content.Context
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.connection.ShellControl
import app.receptor.broker.ui.Nav
import app.receptor.uikit.page.Tone
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.broker.ui.screens.connect.AddressWords
import receptor.core.connection.AddressCheck

internal fun buildAddressCheck(app: BrokerApp, context: Context, nav: Nav, s: ShellControl.Status): Check {
    val check = AddressCheck.build(
        s.hostedState,
        app.prefs.parseHostedKind(),
        s.hostedUrl != null,
        app.prefs.gatewaySignIn,
        app.shell.isHostedGiveUpPending,
    )
    val words = AddressWords(app.relayChoice.findOwnServerHost(), context::getStringWithArgs)
    val text = when (check.state) {
        AddressCheck.State.READY -> context.getString(R.string.settings_check_gateway_ready, words.name)
        AddressCheck.State.CONNECTING -> context.getString(R.string.settings_check_address_connecting, words.name)
        AddressCheck.State.FAILED -> if (words.ownServerHost != null) words.toFailureLine(s.hostedError) else context.getString(R.string.settings_check_address_failed, s.hostedError ?: context.getString(R.string.settings_check_address_no_relay))
        AddressCheck.State.OFF -> context.getString(R.string.settings_check_address_off, words.name)
        AddressCheck.State.NOT_LINKED -> context.getString(R.string.settings_check_address_not_linked, words.name)
    }
    val tone = when (check.state) {
        AddressCheck.State.READY -> Tone.Ok
        AddressCheck.State.FAILED, AddressCheck.State.NOT_LINKED -> Tone.Danger
        AddressCheck.State.CONNECTING, AddressCheck.State.OFF -> Tone.Ask
    }
    if (!check.isSignInOffered) return Check(text, tone)
    return Check(text, tone, context.getString(R.string.settings_fix_sign_in)) { nav.pushAddress() }
}
