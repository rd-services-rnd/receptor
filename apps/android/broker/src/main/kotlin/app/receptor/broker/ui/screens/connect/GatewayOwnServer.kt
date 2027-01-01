package app.receptor.broker.ui.screens.connect

import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Para
import app.receptor.uikit.theme.Dimens
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.broker.ui.*

@Composable
internal fun AddressPurpose(ownServerHost: String?) = Para(ownServerHost ?: stringResource(R.string.connect_address_purpose))

@Composable
internal fun PrivacyNote() = LearnMore(label = R.string.connect_privacy) { LinkedText(R.string.connect_privacy_note) }

@Composable
internal fun ColumnScope.ChooseAnotherServer(nav: Nav) {
    Gap(Dimens.itemGap)
    QuietButton(stringResource(R.string.relay_change), { nav.push(Route.AddRelay()) }, edge = QuietEdge.START)
    QuietButton(stringResource(R.string.relay_use_receptor), { nav.push(Route.AddRelay(isReceptor = true)) }, edge = QuietEdge.START)
}
