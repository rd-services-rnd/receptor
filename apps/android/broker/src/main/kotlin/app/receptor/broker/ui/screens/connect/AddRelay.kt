package app.receptor.broker.ui.screens.connect

import app.receptor.uikit.R as KitR
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.control.TextLine
import app.receptor.uikit.page.CodeBlock
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Para
import app.receptor.uikit.theme.Dimens
import app.receptor.broker.apps.openIntent
import android.content.Intent
import android.provider.MediaStore
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.BuildConfig
import app.receptor.broker.R
import app.receptor.broker.ui.*
import kotlinx.coroutines.launch
import receptor.core.connect.ConnectStep
import receptor.core.connection.RelayChoice
import receptor.core.connection.RelayProposal
import receptor.server.hosted.RelayDiscovery

@Composable
internal fun AddRelay(app: BrokerApp, nav: Nav, route: Route.AddRelay, tick: Long) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fp = rememberFingerprint()
    val current = remember(tick) { app.relayChoice }
    val canChange = remember(tick) { app.relays.canChange() }
    var link by remember(route) { mutableStateOf(route.link.orEmpty()) }
    val proposal = remember(link) { RelayProposal.find(link, BuildConfig.RELAY_NARROW_KEY, BrokerLog::recordFailure) }
    var checking by remember(route) { mutableStateOf(false) }
    var failed by remember(link) { mutableStateOf(false) }
    val use = stringResource(R.string.relay_use)
    val title = stringResource(if (route.isReceptor) R.string.common_receptor_address else R.string.relay_title)
    Page(title, nav) {
        if (!canChange) {
            Para(stringResource(if (app.access.isPaused()) R.string.relay_paused else R.string.relay_busy))
            Gap(Dimens.section)
            FilledButton(stringResource(R.string.relay_manage), { nav.pushAddress() }, Modifier.fillMaxWidth())
        } else if (proposal == null && !route.isReceptor) {
            Para(stringResource(R.string.relay_scan))
            Gap(Dimens.itemGap)
            FilledButton(stringResource(R.string.relay_camera), {
                openIntent(context, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            }, Modifier.fillMaxWidth())
            Gap(Dimens.section)
            TextLine(link, { link = it.trim().take(RelayProposal.MAX_LINK_CHARS + 1) }, stringResource(R.string.relay_paste))
            if (link.isNotEmpty()) Para(stringResource(R.string.relay_invalid))
        } else {
            val host = proposal?.origin?.host ?: RelayChoice.RECEPTOR_GATEWAY.removePrefix("https://")
            if (proposal != null) {
                Para(host)
                Gap(Dimens.itemGap)
                Para(stringResource(R.string.relay_check))
                CodeBlock(proposal.fingerprint)
                Gap(Dimens.itemGap)
                Para(stringResource(R.string.relay_trust))
            } else {
                Para(stringResource(R.string.relay_default))
                Para(stringResource(R.string.connect_gateway_passes_through))
                LearnMore(stringResource(R.string.connect_gateway_learn_more))
            }
            Gap(Dimens.section)
            if (failed) Para(stringResource(R.string.relay_failed))
            FilledButton(if (checking) stringResource(R.string.web_checking) else use, {
                fp.ask(use, host) {
                    scope.launch {
                        checking = true
                        try {
                            val verified = proposal == null || RelayDiscovery.check(proposal, BrokerLog::recordFailure)
                            if (nav.current != route) return@launch
                            if (verified && app.relays.select(current, proposal)) {
                                val destination = if (nav.isInSetup()) null else if (nav.stack.any { it is Route.Connect && it.step == ConnectStep.Choose }) {
                                    ConnectStep.Choose
                                } else ConnectStep.ManageAddress
                                nav.pop()
                                nav.pushOrReturnTo(destination?.let(Route::Connect) ?: Route.Setup)
                                app.shell.startGatewaySignIn(destination)?.let { openUrl(context, it) }
                            } else failed = true
                        } finally {
                            checking = false
                        }
                    }
                }
            }, Modifier.fillMaxWidth(), enabled = !checking)
            QuietButton(stringResource(KitR.string.common_cancel), { nav.pop() }, edge = QuietEdge.START)
        }
    }
}
