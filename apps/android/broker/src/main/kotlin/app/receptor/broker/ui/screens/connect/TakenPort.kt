package app.receptor.broker.ui.screens.connect

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.uikit.page.BannerAction
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.page.StatusLine
import app.receptor.uikit.page.Tone
import app.receptor.broker.ui.screens.home.NeedsYou
import app.receptor.broker.ui.screens.settings.Check
import receptor.core.connection.ListenPort

@Composable
internal fun TakenPortLine(port: ListenPort) {
    StatusLine(stringResource(R.string.port_taken, port.number), Tone.Danger, Modifier.padding(start = Dimens.unit))
}

internal fun buildTakenPortCards(ports: Set<ListenPort>, getText: (Int, List<Any>) -> String, restart: () -> Unit): List<NeedsYou> =
    listNumbers(ports).map { number ->
        NeedsYou(
            getText(R.string.port_taken, listOf(number)),
            getText(R.string.port_taken_text, emptyList()),
            actions = listOf(BannerAction(getText(R.string.home_restart, emptyList()), restart)),
        )
    }

internal fun buildListeningChecks(
    ports: Set<ListenPort>,
    tailnetIp: String?,
    getText: (Int, List<Any>) -> String,
    restart: () -> Unit,
): List<Check> {
    val taken = listNumbers(ports).map { number ->
        Check(getText(R.string.port_taken, listOf(number)), Tone.Danger, getText(R.string.settings_fix_restart, emptyList()), restart)
    }
    val listening = when {
        ListenPort.THIS_PHONE in ports || ListenPort.TAILNET in ports -> null
        tailnetIp != null -> Check(getText(R.string.settings_check_listening_tailnet, listOf(tailnetIp)), Tone.Ok)
        else -> Check(getText(R.string.settings_check_listening_local, emptyList()), Tone.Ask)
    }
    return listOfNotNull(listening) + taken
}

private fun listNumbers(ports: Set<ListenPort>): List<Int> = ports.map { it.number }.distinct().sorted()
