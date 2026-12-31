package app.receptor.broker.ui.screens.setup

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.screens.connect.AccountToLink
import app.receptor.broker.ui.screens.connect.GatewayConfirm
import app.receptor.broker.ui.screens.connect.GatewayGiveUp
import app.receptor.broker.ui.screens.connect.GatewayLayout
import app.receptor.broker.ui.screens.connect.GatewayProgressSection
import app.receptor.broker.ui.screens.connect.LinkCodeOffer
import app.receptor.broker.ui.screens.connect.LinkThisPhone
import app.receptor.broker.ui.screens.connect.WhoRunsTheAddress
import app.receptor.broker.ui.screens.connect.rememberGatewayView
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.page.DecisionPage
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.ShortPage
import app.receptor.uikit.theme.Dimens
import receptor.core.gateway.GatewayProgress
import receptor.core.gateway.GatewaySignIn
import receptor.core.setup.PhoneLink

@Composable
internal fun LinkPage(app: BrokerApp, tick: Long, onUp: (() -> Unit)?) {
    val view = rememberGatewayView(app, tick)
    val ownServerHost = app.relayChoice.findOwnServerHost()
    val confirming = view.confirming
    if (confirming != null) return ConfirmAccountPage(app, confirming, ownServerHost, onUp)
    val layout = GatewayLayout.decide(view.progress, view.isReady, view.isGivingUp, view.linkCodeState)
    DecisionPage(stringResource(if (ownServerHost == null) R.string.common_receptor_address else R.string.relay_title), onUp, actions = {}) {
        WhoRunsTheAddress(ownServerHost)
        Gap(Dimens.inset)
        GatewayProgressSection(app, view.progress, view.status.hostedUrl, isReadyToManage = false, view.status.hostedState)
        if (layout.linkCode == LinkCodeOffer.LinkAgain) {
            SectionLabel(stringResource(R.string.connect_gateway_link_again), top = Dimens.stackGap)
            LinkThisPhone(app, view.linkCodeState, view.isPaused)
        }
        if (layout.isGiveUpOffered && view.progress != GatewayProgress.Ready) GatewayGiveUp(app, view.status, view.isPaused)
    }
}

@Composable
internal fun ConfirmAccountPage(app: BrokerApp, confirming: GatewaySignIn.Confirming, ownServerHost: String?, onUp: (() -> Unit)?) =
    ShortPage(stringResource(R.string.connect_gateway_confirm), onUp, actions = {}) {
        AccountToLink(confirming.account)
        WhoRunsTheAddress(ownServerHost, stringResource(R.string.connect_requests_pass_through))
        Gap(Dimens.inset)
        GatewayConfirm(app, confirming)
    }

@Composable
internal fun PausedPage(onUp: (() -> Unit)?, onResume: () -> Unit) = ShortPage(stringResource(R.string.notify_status_title_paused), onUp, actions = {
    FilledButton(stringResource(R.string.connections_resume), onResume, Modifier.fillMaxWidth())
}) {
    Para(stringResource(R.string.setup_paused_line))
}

internal fun findPhoneLink(app: BrokerApp): PhoneLink {
    val signIn = app.prefs.gatewaySignIn
    val isConfirming = signIn is GatewaySignIn.Confirming && signIn.isCurrentAt(app.clock.now())
    return PhoneLink.decide(
        hasAcceptedTerms = app.prefs.hasAcceptedTerms,
        isConfirming = isConfirming,
        hasAddress = app.shell.findPublicAddress() != null || app.shell.isAddressOutOfReach(),
        isSignInOffered = app.shell.status().let {
            GatewaySignIn.isOffered(app.prefs.parseHostedKind(), it.hostedState, it.hostedUrl != null, signIn, app.shell.isHostedGiveUpPending)
        },
    )
}
