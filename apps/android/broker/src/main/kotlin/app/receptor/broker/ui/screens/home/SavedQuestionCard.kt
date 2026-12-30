package app.receptor.broker.ui.screens.home

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.approval.SignInOffer
import app.receptor.broker.notify.BrokerNotifications
import app.receptor.broker.notify.clearConnected
import app.receptor.broker.ui.LocalIsPreviewBeneath
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.Route
import app.receptor.broker.ui.screens.connect.askInApp
import app.receptor.broker.ui.screens.connect.toAskLabel
import app.receptor.uikit.control.Pill
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.page.Card
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import receptor.core.abilities.AbilityId
import receptor.core.agents.PhoneToAsk
import receptor.core.auth.Connection
import receptor.core.connect.ConnectStep
import receptor.core.connect.FirstQuestion
import receptor.core.setup.UnfinishedSetup

private const val PHONE_CHECK_MS = 3_000L

internal fun canAskNow(question: FirstQuestion, sharedAbilities: Set<AbilityId>, hasOffer: Boolean): Boolean =
    question.ability == null || question.ability in sharedAbilities && hasOffer

internal fun findSavedQuestion(app: BrokerApp, unfinished: UnfinishedSetup?, unreachableIds: Set<String>): UnfinishedSetup.Ask? {
    if (unfinished !is UnfinishedSetup.Ask || unfinished.connection.id in unreachableIds) return null
    val agentId = unfinished.connection.id
    val hasOffer = SignInOffer.findShared(app, unfinished.question, agentId) != null
    return unfinished.takeIf { canAskNow(it.question, Abilities.listChosenForAgent(app, agentId), hasOffer) }
}

@Composable
internal fun SavedQuestionCard(app: BrokerApp, nav: Nav, saved: UnfinishedSetup.Ask) {
    val context = LocalContext.current
    if (!LocalIsPreviewBeneath.current) LaunchedEffect(saved.connection.id) { BrokerNotifications.clearConnected(app, saved.connection.id) }
    Card {
        Text(saved.question.title, style = ReceptorTheme.type.body, color = ReceptorTheme.colors.text)
        FlowRow(
            Modifier.fillMaxWidth().padding(top = Dimens.labelGap),
            horizontalArrangement = Arrangement.spacedBy(Dimens.stackGap, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(Dimens.stackGap),
        ) {
            QuietButton(stringResource(R.string.common_dismiss), {
                app.prefs.forgetFirstQuestion()
                app.changed()
            })
            Pill(toAskLabel(saved.client, context::getString), { askOnThisPhone(app, nav, context, saved) })
        }
    }
}

private fun askOnThisPhone(app: BrokerApp, nav: Nav, context: Context, unfinished: UnfinishedSetup.Ask) {
    val phones = app.shell.agentPhones
    app.scope.launch {
        if (unfinished.client.appHost != null) withTimeoutOrNull(PHONE_CHECK_MS) { phones.check() }
        val phone = phones.findPhoneToAsk(unfinished.client)
        withContext(Dispatchers.Main) {
            if (phone == PhoneToAsk.NotIdentified) nav.push(Route.Connect(ConnectStep.AddClient(unfinished.client)))
            else askInApp(context, unfinished.client, unfinished.question.toPrompt(phone))
        }
    }
}

@Composable
internal fun ForgetAnsweredQuestion(app: BrokerApp, connections: List<Connection>) {
    if (LocalIsPreviewBeneath.current) return
    val isAnswered = UnfinishedSetup.isAnswered(connections)
    LaunchedEffect(isAnswered) { if (isAnswered) app.prefs.forgetFirstQuestion() }
}
