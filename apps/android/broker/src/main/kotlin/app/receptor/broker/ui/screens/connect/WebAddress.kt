package app.receptor.broker.ui.screens.connect

import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.page.Tone
import app.receptor.uikit.page.StatusLine
import app.receptor.uikit.control.DestructiveButton
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.padding
import app.receptor.uikit.R as KitR
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.control.TextLine
import app.receptor.uikit.control.TonalButton
import app.receptor.uikit.page.CodeBlock
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.LocalPageAction
import app.receptor.uikit.page.Page
import app.receptor.uikit.page.Para
import app.receptor.uikit.sheet.ConfirmDialog
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.theme.Dimens
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.R
import app.receptor.broker.remote.WebAddresses
import app.receptor.broker.ui.*
import kotlinx.coroutines.launch
import receptor.core.auth.Connection
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import receptor.core.connection.RelayChoice
import receptor.core.connection.ListenPort
import receptor.core.connection.PublicOrigin
import receptor.server.direct.AddressCheck

@Composable
internal fun WebAddress(app: BrokerApp, nav: Nav, signedIn: Connection?, tick: Long, onUp: () -> Unit) {
    val saved = remember(tick) { app.prefs.findDirectOrigin() }
    val isPortTaken = remember(tick) { ListenPort.WEB_ADDRESS in app.shell.status().takenPorts }
    val fp = rememberFingerprint()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by rememberSaveable(saved) { mutableStateOf(saved?.base ?: "https://") }
    var removing by rememberSaveable(saved) { mutableStateOf(false) }
    var editing by rememberSaveable(saved) { mutableStateOf(saved == null) }
    var checking by remember(saved) { mutableStateOf(false) }
    var result by remember(saved) { mutableStateOf<AddressCheck?>(null) }
    val keySheets = rememberAccessKeySheets(saved)
    val listenState = rememberListenState(app)
    if (signedIn != null && !editing && !removing && !keySheets.isOpen) {
        Connected(app, nav, signedIn, ConnectClient.OTHER, tick)
        return
    }
    val title = stringResource(R.string.web_title)
    val save = stringResource(R.string.web_save)
    Page(title, onUp, LocalPageAction.current) {
        if (saved == null) {
            Para(stringResource(R.string.web_leads_here))
            Gap(Dimens.itemGap)
        }
        if (editing) {
            val proposed = remember(text) { PublicOrigin.findDirect(text, BrokerLog::recordFailure)?.takeUnless { it.base == RelayChoice.RECEPTOR_GATEWAY || it.base == app.relayChoice.gateway } }
            TextLine(
                text, { text = it }, stringResource(R.string.web_label),
                error = if (proposed == null && text != "https://") stringResource(R.string.web_invalid) else null,
            )
            Gap(Dimens.itemGap)
            Para(stringResource(R.string.web_trust))
            if (saved != null) Para(stringResource(R.string.web_sign_out))
            Gap(Dimens.section)
            FilledButton(save, {
                if (proposed != null) fp.ask(save, proposed.host) { WebAddresses.save(app, saved, proposed) }
            }, Modifier.fillMaxWidth(), enabled = proposed != null && proposed != saved, icon = Glyphs.fingerprint)
            if (saved != null) QuietButton(stringResource(KitR.string.common_cancel), { editing = false; text = saved.base }, edge = QuietEdge.START)
        } else if (saved != null) {
            val address = "${saved.base}/mcp"
            CodeBlock(address)
            Gap(Dimens.itemGap)
            if (isPortTaken) TakenPortLine(ListenPort.WEB_ADDRESS)
            else TonalButton(stringResource(R.string.connections_copy), { copy(context, title, address) }, Modifier.fillMaxWidth())
            Gap(Dimens.itemGap)
            FilledButton(stringResource(if (checking) R.string.web_checking else R.string.web_check), {
                checking = true
                result = null
                scope.launch {
                    try {
                        val challenge = app.ids.token()
                        val proof = AddressCheck.proof(app.addressCheckKey, challenge)
                        result = AddressCheck.fetch(saved, challenge, proof, BrokerLog::recordFailure)
                    } finally {
                        checking = false
                    }
                }
            }, Modifier.fillMaxWidth(), enabled = !checking)
            result?.let {
                Gap(Dimens.itemGap)
                StatusLine(
                    stringResource(it.toLine()), if (it == AddressCheck.REACHED) Tone.Ok else Tone.Danger,
                    Modifier.padding(start = Dimens.unit).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            Gap(Dimens.section)
            if (!isPortTaken) {
                Waiting(app, ConnectStep.WebAddress, ConnectClient.OTHER, tick, listenState, asksToKeepOpen = true)
                Gap(Dimens.section)
            }
            if (!isPortTaken || keySheets.isOpen) CreateAccessKey(app, saved, keySheets)
            QuietButton(stringResource(R.string.web_change), { editing = true }, edge = QuietEdge.START)
            Gap(Dimens.section)
            DestructiveButton(stringResource(R.string.web_remove), { removing = true }, Modifier.fillMaxWidth())
        }
    }
    if (removing) {
        ConfirmDialog(saved?.host, stringResource(R.string.web_sign_out), SheetAction(stringResource(R.string.web_remove), SheetAction.Kind.DESTRUCTIVE) {
            WebAddresses.save(app, saved, null)
        }, onDismiss = { removing = false })
    }
}

private fun AddressCheck.toLine(): Int = when (this) {
    AddressCheck.REACHED -> R.string.web_ok
    AddressCheck.DNS -> R.string.web_dns
    AddressCheck.TLS -> R.string.web_tls
    AddressCheck.WRONG_HOST -> R.string.web_wrong
    AddressCheck.NO_ANSWER -> R.string.web_no_answer
}
