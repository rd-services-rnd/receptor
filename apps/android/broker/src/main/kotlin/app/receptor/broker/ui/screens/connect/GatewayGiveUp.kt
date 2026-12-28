package app.receptor.broker.ui.screens.connect

import app.receptor.uikit.control.DestructiveButton
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.StatusLine
import app.receptor.uikit.page.Tone
import app.receptor.uikit.sheet.ConfirmDialog
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.theme.Dimens
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.connection.ShellControl
import app.receptor.broker.ui.*
import receptor.core.wire.RuntimeHeartbeat

@Composable
internal fun ColumnScope.GatewayGiveUp(app: BrokerApp, status: ShellControl.Status, isPaused: Boolean) {
    val words = getAddressWords(app)
    var confirming by rememberSaveable { mutableStateOf(false) }
    Gap(Dimens.section)
    if (app.shell.isHostedGiveUpStartFailed) {
        StatusLine(stringResource(R.string.installer_runtime_unavailable), Tone.Danger, Modifier.padding(start = Dimens.unit))
        Gap(Dimens.stackGap)
    } else if (app.shell.isHostedGiveUpFailed && status.hostedState != RuntimeHeartbeat.HOSTED_FAILED) {
        StatusLine(words.removeFailed, Tone.Danger, Modifier.padding(start = Dimens.unit))
        Gap(Dimens.stackGap)
    }
    DestructiveButton(stringResource(R.string.connect_hosted_give_up), { confirming = true }, Modifier.fillMaxWidth(), enabled = !isPaused)
    if (confirming) {
        ConfirmDialog(
            words.removeTitle,
            words.removeLine,
            SheetAction(stringResource(R.string.connect_hosted_give_up), SheetAction.Kind.DESTRUCTIVE) { app.shell.giveUpHostedAddress() },
            { confirming = false },
        )
    }
}
