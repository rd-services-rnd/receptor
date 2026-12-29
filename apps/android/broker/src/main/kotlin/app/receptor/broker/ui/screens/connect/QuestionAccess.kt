package app.receptor.broker.ui.screens.connect

import android.net.Uri
import android.provider.DocumentsContract
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.permission.HealthPermission
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.R
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.GrantStepText
import app.receptor.broker.approval.SignInOffer
import app.receptor.broker.approval.findPendingQuestion
import app.receptor.broker.health.HealthRecordTypes
import app.receptor.broker.health.hasEnoughDays
import app.receptor.broker.ui.LocalIsPreviewBeneath
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.broker.ui.screens.RestrictedAccessGuide
import app.receptor.broker.ui.screens.SetupPage
import app.receptor.broker.ui.screens.abilities.addHealthChosen
import app.receptor.broker.ui.screens.files.PickFailure
import app.receptor.broker.ui.screens.files.rememberItemPicker
import app.receptor.broker.ui.screens.files.rememberPhotoPicker
import app.receptor.broker.ui.screens.rememberGrantActions
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.WorkingRow
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import receptor.core.abilities.AbilityId
import receptor.core.abilities.GrantKind
import receptor.core.abilities.GrantStep
import receptor.core.cli.health.HealthDayNotes
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import receptor.core.connect.FirstQuestion
import receptor.core.connect.QuestionStep

private val cameraFolder: Uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:DCIM/Camera")

@Composable
internal fun QuestionAccess(app: BrokerApp, nav: Nav, step: ConnectStep, tick: Long, content: @Composable () -> Unit) {
    val resumed = rememberResumeCount()
    val question = remember(tick, resumed) { findPendingQuestion(app) }
    val hasAccess = remember(tick, resumed, question) { SignInOffer.find(app) != null }
    var hasEnough by rememberSaveable(question) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(resumed) { if (hasEnough == false) hasEnough = null }
    val agent = (step as? ConnectStep.AddClient)?.client ?: ConnectClient.OTHER
    val stage = QuestionStep.decide(question, hasAccess, hasEnough)
    if (stage == QuestionStep.READY || question == null) return content()

    fun ask(next: FirstQuestion) {
        app.prefs.firstQuestion = next
        app.changed()
    }

    val connectWithout = { ask(FirstQuestion.HELP_ME_CHOOSE) }
    val up: () -> Unit = { nav.pop() }
    when (stage) {
        QuestionStep.GIVE_ACCESS -> when (question.ability) {
            AbilityId.FILES -> ChoosePhotos(app, agent.agentName, up, connectWithout)
            AbilityId.HEALTH -> AllowAccess(app, tick, R.string.setup_health_title, R.string.setup_health_line, buildHealthStep(question), question.ability, agent.agentName, up, connectWithout)
            else -> AllowAccess(app, tick, R.string.setup_usage_title, R.string.setup_usage_line, GrantStep(GrantKind.USAGE_ACCESS), question.ability, agent.agentName, up, connectWithout)
        }
        QuestionStep.CHECK_DAYS -> {
            if (!LocalIsPreviewBeneath.current) LaunchedEffect(question) {
                hasEnough = BrokerLog.catchAndRecordFailureRethrowingCancellation("Recent days could not be counted") {
                    hasEnoughDays(app, question.healthType.orEmpty())
                }.getOrDefault(true)
            }
            SetupPage(stringResource(R.string.setup_days_checking_title), up, buttons = {}) { WorkingRow(stringResource(R.string.setup_days_checking)) }
        }
        else -> TooFewDays(app, tick, question, up, ::ask)
    }
}

private fun buildHealthStep(question: FirstQuestion): GrantStep =
    GrantStep(GrantKind.HEALTH_CONNECT, listOfNotNull(question.healthType?.let { HealthPermission.getReadPermission(HealthRecordTypes.all.getValue(it)) }))

@Composable
private fun ChoosePhotos(app: BrokerApp, agent: String, onUp: () -> Unit, onConnectWithout: () -> Unit) {
    val folder = rememberItemPicker(app, cameraFolder) { app.sharedFiles.owner.addItem(it) }
    val photos = rememberPhotoPicker(app) { app.sharedFiles.owner.addPhotos(it) }
    AccessPage(stringResource(R.string.setup_photos_title, agent), onUp, onConnectWithout, buttons = {
        FilledButton(stringResource(R.string.setup_photos_folder), folder.pickFolder, Modifier.fillMaxWidth())
        QuietButton(stringResource(R.string.setup_photos_single), photos.pick)
    }) {
        Para(stringResource(R.string.setup_photos_line, agent))
        PickFailure(folder.outcome)
        PickFailure(photos.outcome)
    }
}

@Composable
private fun AllowAccess(
    app: BrokerApp,
    tick: Long,
    @StringRes title: Int,
    @StringRes line: Int,
    step: GrantStep,
    ability: AbilityId?,
    agent: String,
    onUp: () -> Unit,
    onConnectWithout: () -> Unit,
) {
    val context = LocalContext.current
    val resumed = rememberResumeCount()
    val actions = rememberGrantActions(app)
    var isGuided by rememberSaveable { mutableStateOf(false) }
    val text = GrantStepText.toText(step, isBlocked = false)
    val refused = ability?.takeIf { actions.wasTried(step.kind) }?.let { Abilities.find(it, app.features) }
    val isHealthRefused = refused != null && step.kind == GrantKind.HEALTH_CONNECT
    LaunchedEffect(resumed, isHealthRefused) {
        val wanted = step.permissions.toSet()
        if (isHealthRefused && Abilities.listHeldHealthPermissions(app).containsAll(wanted)) addHealthChosen(app, wanted)
    }
    val heading = if (refused == null) stringResource(title, agent) else stringResource(R.string.setup_access_off, stringResource(refused.title))
    AccessPage(heading, onUp, onConnectWithout, buttons = {
        FilledButton(
            stringResource(if (refused == null) text.button else R.string.setup_access_settings),
            { if (isHealthRefused) actions.openHealthSettings() else actions.request(step) { isGuided = true } },
            Modifier.fillMaxWidth(),
        )
    }) {
        if (refused != null) Para(stringResource(R.string.setup_access_off_line, agent))
        Para(stringResource(line), top = if (refused == null) 0.dp else Dimens.labelGap)
        if (step.kind == GrantKind.USAGE_ACCESS) Para(text.buildLine(context::getStringWithArgs), top = Dimens.labelGap)
    }
    if (isGuided) {
        val facts = remember(tick, resumed) { Abilities.getGrantFacts(app) }
        RestrictedAccessGuide(step.kind, facts, actions) { isGuided = false }
    }
}

@Composable
private fun AccessPage(title: String, onUp: () -> Unit, onConnectWithout: () -> Unit, buttons: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
    SetupPage(title, onUp, buttons = {
        buttons()
        QuietButton(stringResource(R.string.setup_access_without), onConnectWithout)
    }) {
        Gap(Dimens.labelGap)
        content()
    }
}

@Composable
private fun TooFewDays(app: BrokerApp, tick: Long, question: FirstQuestion, onUp: () -> Unit, onAsk: (FirstQuestion) -> Unit) {
    val others = remember(tick, question) { FirstQuestion.listOffered(Abilities.listAvailable(app)) - question + FirstQuestion.HELP_ME_CHOOSE }
    SetupPage(stringResource(R.string.setup_days_title), onUp, buttons = {}) {
        Para(stringResource(R.string.setup_days_line, HealthDayNotes.ENOUGH_DAYS))
        SectionLabel(stringResource(R.string.setup_days_other))
        Group {
            others.forEach { other -> item { ListRow(other.title, onClick = { onAsk(other) }) } }
        }
    }
}
