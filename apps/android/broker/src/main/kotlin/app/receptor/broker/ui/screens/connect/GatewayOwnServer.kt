package app.receptor.broker.ui.screens.connect

import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Para
import app.receptor.uikit.theme.Dimens
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.broker.ui.*

@Composable
internal fun ColumnScope.WhoRunsTheAddress(ownServerHost: String?, @StringRes passesThrough: Int = R.string.connect_gateway_passes_through) {
    if (ownServerHost == null) {
        Para(stringResource(passesThrough))
        LearnMore(stringResource(R.string.connect_gateway_learn_more))
    } else {
        Para(ownServerHost)
        Gap(Dimens.stackGap)
        Para(stringResource(R.string.relay_trust))
    }
}

@Composable
internal fun ColumnScope.ChooseAnotherServer(nav: Nav) {
    Gap(Dimens.itemGap)
    QuietButton(stringResource(R.string.relay_change), { nav.push(Route.AddRelay()) }, edge = QuietEdge.START)
    QuietButton(stringResource(R.string.relay_use_receptor), { nav.push(Route.AddRelay(isReceptor = true)) }, edge = QuietEdge.START)
}
