package app.receptor.broker.ui.screens.connect

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.uikit.control.TonalButton
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.StatusLine
import app.receptor.uikit.page.Tone
import app.receptor.uikit.theme.Dimens

@Composable
internal fun PausedNotice(app: BrokerApp) {
    StatusLine(stringResource(R.string.notify_status_title_paused), Tone.Ask)
    Para(stringResource(R.string.setup_paused_line))
    Gap(Dimens.stackGap)
    TonalButton(stringResource(R.string.connections_resume), app::resume, Modifier.fillMaxWidth())
}
