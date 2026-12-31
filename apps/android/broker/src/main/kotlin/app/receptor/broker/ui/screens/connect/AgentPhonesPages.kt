package app.receptor.broker.ui.screens.connect

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.broker.approval.toLastSeen
import app.receptor.broker.ui.screens.setup.scenes.Scenes
import app.receptor.uikit.R as KitR
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.drawing.Scene
import app.receptor.uikit.drawing.SceneDrawing
import app.receptor.uikit.drawing.getDrawingHeight
import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.Card
import app.receptor.uikit.page.DecisionPage
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.ShortPage
import app.receptor.uikit.page.WorkingRow
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import receptor.core.agents.AdditionProgress
import receptor.core.agents.AdditionProgress.Problem
import receptor.core.agents.ConnectedAgent
import receptor.core.agents.ConnectedPhone
import receptor.core.connect.SetupEnding

internal class AgentPhonesActions(
    val agentName: String,
    val progress: AdditionProgress = AdditionProgress.Idle,
    val isAsking: Boolean = false,
    val onUp: () -> Unit = {},
    val onAdd: (ConnectedAgent, ConnectedPhone?) -> Unit = { _, _ -> },
    val onCheckAgain: () -> Unit = {},
    val onOpenAgents: () -> Unit = {},
) {
    val isIdle: Boolean get() = progress != AdditionProgress.Working
}

private class PhoneChoice(val title: String, val line: String?, val onChoose: () -> Unit)

@Composable
internal fun CheckingPhones(agent: String, onUp: () -> Unit) =
    DecisionPage(stringResource(R.string.approval_connect, agent), onUp, actions = {}) { WorkingRow(stringResource(R.string.agent_phones_checking, agent)) }

@Composable
internal fun CheckFailed(actions: AgentPhonesActions) =
    ShortPage(stringResource(R.string.agent_phones_check_failed, actions.agentName), actions.onUp, actions = {
        FilledButton(stringResource(KitR.string.common_try_again), actions.onCheckAgain, Modifier.fillMaxWidth())
        QuietButton(stringResource(R.string.agent_phones_open_agents), actions.onOpenAgents, edge = QuietEdge.START)
    }) {}

@Composable
internal fun ChooseInAgents(actions: AgentPhonesActions) =
    ShortPage(stringResource(R.string.agent_phones_choose_in_agents, actions.agentName), actions.onUp, actions = {
        FilledButton(stringResource(R.string.agent_phones_open_agents), actions.onOpenAgents, Modifier.fillMaxWidth())
        QuietButton(stringResource(KitR.string.common_try_again), actions.onCheckAgain, edge = QuietEdge.START)
    }) {
        Para(stringResource(R.string.agent_phones_choose_in_agents_line, actions.agentName))
    }

@Composable
internal fun NotOnAccount(actions: AgentPhonesActions, onAddAgent: () -> Unit) =
    ShortPage(stringResource(R.string.agent_phones_not_on_account, actions.agentName), actions.onUp, actions = {
        FilledButton(stringResource(R.string.connect_add_to, actions.agentName), onAddAgent, Modifier.fillMaxWidth())
        QuietButton(stringResource(KitR.string.common_try_again), actions.onCheckAgain, edge = QuietEdge.START)
    }) {
        Para(stringResource(R.string.agent_phones_not_on_account_line))
    }

@Composable
internal fun AddInAgents(actions: AgentPhonesActions) =
    ShortPage(stringResource(R.string.agent_phones_add_in_agents), actions.onUp, actions = {
        FilledButton(stringResource(R.string.agent_phones_open_agents), actions.onOpenAgents, Modifier.fillMaxWidth())
    }) {
        Para(stringResource(R.string.agent_phones_add_in_agents_line, actions.agentName))
    }

@Composable
internal fun WaitingForPhone(agent: ConnectedAgent, actions: AgentPhonesActions) =
    DecisionPage(stringResource(R.string.connect_is_connected, actions.agentName), actions.onUp, actions = {
        FilledButton(stringResource(R.string.agent_phones_add), { actions.onAdd(agent, null) }, Modifier.fillMaxWidth(), enabled = actions.isIdle)
    }) {
        Progress(actions)
    }

@Composable
internal fun MaybeSamePhone(agent: ConnectedAgent, phone: ConnectedPhone, ownName: String?, actions: AgentPhonesActions) {
    val title = if (phone.name == ownName && phone.hasPlainName) stringResource(R.string.agent_phones_same_named, phone.name) else stringResource(R.string.agent_phones_same)
    ChoicePage(
        title, Scenes.samePhone, actions,
        listOf(
            PhoneChoice(stringResource(R.string.agent_phones_replace_old), stringResource(R.string.agent_phones_replace_old_line)) { actions.onAdd(agent, phone) },
            findAddChoice(agent, actions, R.string.agent_phones_another_phone, R.string.agent_phones_keep_both),
        ),
    ) {
        Text(stringResource(R.string.agent_phones_linked, phone.label, actions.agentName), style = ReceptorTheme.type.title, color = ReceptorTheme.colors.text)
        Text(toLastSeen(LocalContext.current, phone), style = ReceptorTheme.type.small, color = ReceptorTheme.colors.text2)
    }
}

@Composable
internal fun AnotherPhone(agent: ConnectedAgent, phone: ConnectedPhone, ownName: String?, actions: AgentPhonesActions) {
    val lastSeen = toLastSeen(LocalContext.current, phone)
    val isClear = phone.name != ownName && phone.hasPlainName
    ChoicePage(
        if (isClear) stringResource(R.string.agent_phones_uses_yours, actions.agentName, phone.name) else stringResource(R.string.agent_phones_already_connected, actions.agentName),
        Scenes.twoPhones, actions,
        listOf(
            findAddChoice(agent, actions, R.string.agent_phones_add, R.string.agent_phones_keep_both),
            if (isClear) PhoneChoice(stringResource(R.string.agent_phones_replace_yours, phone.name), lastSeen) { actions.onAdd(agent, phone) }
            else PhoneChoice(stringResource(R.string.agent_phones_replace_old), "${phone.label}. $lastSeen") { actions.onAdd(agent, phone) },
        ),
    )
}

@Composable
internal fun MaybeOneOfPhones(agent: ConnectedAgent, phones: List<ConnectedPhone>, actions: AgentPhonesActions) = ChoicePage(
    stringResource(R.string.agent_phones_used_before, actions.agentName), Scenes.samePhone, actions,
    toReplaceChoices(agent, phones, actions) + findAddChoice(agent, actions, R.string.agent_phones_another_phone, R.string.agent_phones_keep_others),
    line = stringResource(R.string.agent_phones_used_before_line),
)

@Composable
internal fun SeveralPhones(agent: ConnectedAgent, actions: AgentPhonesActions) {
    var isChoosing by rememberSaveable { mutableStateOf(false) }
    if (isChoosing) return WhichPhone(agent, actions) { isChoosing = false }
    ChoicePage(
        stringResource(R.string.agent_phones_uses_several, actions.agentName, agent.others.size), Scenes.twoPhones, actions,
        listOf(
            findAddChoice(agent, actions, R.string.agent_phones_add, R.string.agent_phones_keep_others),
            PhoneChoice(stringResource(R.string.agent_phones_replace_one), stringResource(R.string.agent_phones_replace_one_line)) { isChoosing = true },
        ),
    )
}

@Composable
internal fun WhichPhone(agent: ConnectedAgent, actions: AgentPhonesActions, onCancel: () -> Unit) {
    BackHandler(onBack = onCancel)
    DecisionPage(stringResource(R.string.agent_phones_which), onCancel, actions = {
        QuietButton(stringResource(KitR.string.common_cancel), onCancel, edge = QuietEdge.START)
        QuietButton(stringResource(R.string.agent_phones_review), actions.onOpenAgents, edge = QuietEdge.START)
    }) {
        Progress(actions)
        Choices(actions, toReplaceChoices(agent, agent.others, actions))
    }
}

@Composable
private fun toReplaceChoices(agent: ConnectedAgent, phones: List<ConnectedPhone>, actions: AgentPhonesActions): List<PhoneChoice> {
    val context = LocalContext.current
    return phones.map { phone -> PhoneChoice(phone.rowName, toLastSeen(context, phone)) { actions.onAdd(agent, phone) } }
}

@Composable
private fun findAddChoice(agent: ConnectedAgent, actions: AgentPhonesActions, @StringRes title: Int, @StringRes line: Int): PhoneChoice? =
    if (actions.progress.hasRoom) PhoneChoice(stringResource(title), stringResource(line)) { actions.onAdd(agent, null) } else null

@Composable
private fun ChoicePage(
    title: String, scene: Scene, actions: AgentPhonesActions, choices: List<PhoneChoice?>,
    line: String? = null, aboutPhone: (@Composable ColumnScope.() -> Unit)? = null,
) = DecisionPage(title, actions.onUp, actions = {}) {
    Progress(actions)
    line?.let {
        Para(it)
        Gap(Dimens.inset)
    }
    val height = getDrawingHeight()
    val picture: (@Composable () -> Unit)? = if (height > Dimens.drawingSmall) { { SceneDrawing(scene, Modifier.fillMaxWidth().height(height)) } } else null
    if (aboutPhone != null || picture != null) {
        Card(picture = picture, content = aboutPhone)
        Gap(Dimens.inset)
    }
    Choices(actions, choices.filterNotNull())
}

@Composable
private fun Choices(actions: AgentPhonesActions, choices: List<PhoneChoice>) = Group {
    choices.forEach { choice -> item { ListRow(choice.title, subtitle = choice.line, enabled = actions.isIdle, onClick = choice.onChoose) } }
}

@Composable
private fun Progress(actions: AgentPhonesActions) {
    when (val progress = actions.progress) {
        AdditionProgress.Idle -> return
        AdditionProgress.Working -> if (actions.isAsking) return else WorkingRow(stringResource(R.string.agent_phones_adding))
        is AdditionProgress.Ended -> Banner(
            stringResource(if (progress.ending == SetupEnding.RAN_OUT) R.string.approval_ran_out_addition else R.string.agent_phones_not_added),
            text = stringResource(R.string.connect_choose_again_below),
        )
        is AdditionProgress.Failed -> {
            Para(stringResource(toProblemText(progress.problem), actions.agentName))
            if (progress.problem == Problem.FULL) QuietButton(stringResource(R.string.connections_manage_phones), actions.onOpenAgents, edge = QuietEdge.START)
        }
    }
    Gap(Dimens.inset)
}

@StringRes
private fun toProblemText(problem: Problem): Int = when (problem) {
    Problem.CHOOSE_AGAIN -> R.string.agent_phones_problem_again
    Problem.EXPIRED -> R.string.agent_phones_problem_expired
    Problem.FULL -> R.string.agent_phones_problem_full
    Problem.UPDATE_NEEDED -> R.string.agent_phones_problem_update
    Problem.NOT_REACHED -> R.string.agent_phones_problem_reach
}
