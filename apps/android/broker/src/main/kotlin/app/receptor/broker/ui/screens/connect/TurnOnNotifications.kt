package app.receptor.broker.ui.screens.connect

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.approval.findPendingQuestion
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.screens.rememberGrantActions
import app.receptor.broker.ui.screens.setup.notificationsOn
import app.receptor.broker.ui.screens.setup.scenes.Scenes
import app.receptor.uikit.control.ButtonStack
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.drawing.SceneDrawing
import app.receptor.uikit.page.Card
import app.receptor.uikit.page.DecisionPage
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Para
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import receptor.core.connect.ConnectClient
import receptor.core.prefs.SetupStep

internal fun isNotificationPageDue(isOn: Boolean, wasAnswered: Boolean, hasQuestion: Boolean): Boolean = hasQuestion && !isOn && !wasAnswered

@Composable
internal fun OrTurnOnNotifications(app: BrokerApp, nav: Nav, client: ConnectClient, tick: Long, content: @Composable () -> Unit) {
    val resumed = rememberResumeCount()
    val isDue = remember(tick, resumed) {
        isNotificationPageDue(notificationsOn(app), app.prefs.isStepSkipped(SetupStep.NOTIFICATIONS), findPendingQuestion(app) != null)
    }
    if (isDue) TurnOnNotifications(app, client, resumed) { nav.pop() } else content()
}

@Composable
private fun TurnOnNotifications(app: BrokerApp, client: ConnectClient, resumed: Int, onUp: () -> Unit) {
    val actions = rememberGrantActions(app)
    var wasAsked by rememberSaveable { mutableStateOf(false) }
    val finish = {
        app.prefs.skipStep(SetupStep.NOTIFICATIONS)
        app.changed()
    }
    LaunchedEffect(resumed) { if (wasAsked) finish() }
    DecisionPage(stringResource(R.string.setup_notify_title), onUp, actions = {
        ButtonStack {
            FilledButton(stringResource(R.string.setup_notify_turn_on), {
                wasAsked = true
                actions.requestNotifications(isDisclosed = true)
            }, Modifier.fillMaxWidth())
            OutlinedButton(stringResource(R.string.common_not_now), finish, Modifier.fillMaxWidth())
        }
    }) {
        Card(picture = { SceneDrawing(Scenes.alert, Modifier.fillMaxWidth().height(Dimens.drawing)) }, content = null)
        Gap(Dimens.inset)
        Para(stringResource(R.string.setup_notify_body, client.agentName))
    }
}
