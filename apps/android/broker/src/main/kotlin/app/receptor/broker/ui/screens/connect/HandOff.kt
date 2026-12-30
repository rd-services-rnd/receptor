package app.receptor.broker.ui.screens.connect

import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.LocalIsPreviewBeneath
import app.receptor.broker.ui.activity
import app.receptor.broker.ui.screens.setup.notificationsOn
import app.receptor.uikit.page.Para
import app.receptor.uikit.sheet.rememberResumeCount
import receptor.core.abilities.AskablePermissions
import receptor.core.connect.NotificationOffer
import receptor.core.prefs.SetupStep

internal class HandOff(
    val offer: NotificationOffer,
    private val keepOffered: () -> Unit,
    private val ask: () -> Unit,
    private val leave: () -> Unit,
) {
    private var isAsking = false

    fun start() {
        if (isAsking) return
        if (offer != NotificationOffer.OFFER) return leave()
        isAsking = true
        keepOffered()
        ask()
    }
}

@Composable
internal fun AskHandOffLine(handOff: HandOff) {
    if (handOff.offer == NotificationOffer.OFF) Para(stringResource(R.string.setup_notify_off), quiet = true)
}

@Composable
internal fun OfferWhileWaiting() {
    val handOff = rememberHandOff {}
    if (!LocalIsPreviewBeneath.current) LaunchedEffect(Unit) { handOff.start() }
}

@Composable
internal fun rememberHandOff(leave: () -> Unit): HandOff {
    val context = LocalContext.current
    val app = BrokerApp.of(context)
    val resumed = rememberResumeCount()
    val currentLeave by rememberUpdatedState(leave)
    var answers by remember { mutableIntStateOf(0) }
    val prompt = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        answers++
        app.changed()
        currentLeave()
    }
    return remember(resumed, answers) {
        HandOff(
            findNotificationOffer(app, context),
            keepOffered = { app.prefs.skipStep(SetupStep.NOTIFICATIONS) },
            ask = { prompt.launch(AskablePermissions.POST_NOTIFICATIONS) },
            leave = { currentLeave() },
        )
    }
}

private fun findNotificationOffer(app: BrokerApp, context: Context): NotificationOffer {
    val permission = AskablePermissions.POST_NOTIFICATIONS
    return NotificationOffer.decide(
        isOn = notificationsOn(app),
        isPermitted = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED,
        wasOffered = app.prefs.isStepSkipped(SetupStep.NOTIFICATIONS) ||
            permission in app.grantRefusals.blocked ||
            context.activity()?.shouldShowRequestPermissionRationale(permission) == true,
    )
}
