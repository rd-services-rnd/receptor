package app.receptor.broker.ui.screens.connect

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.R
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.approval.SignInOffer
import app.receptor.broker.approval.findPendingQuestion
import app.receptor.broker.health.hasEnoughDays
import app.receptor.broker.ui.LocalIsPreviewBeneath
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.screens.RestrictedAccessGuide
import app.receptor.broker.ui.screens.SetupPage
import app.receptor.broker.ui.screens.abilities.addHealthChosen
import app.receptor.broker.ui.screens.files.PickFailure
import app.receptor.broker.ui.screens.files.rememberItemPicker
import app.receptor.broker.ui.screens.files.rememberPhotoPicker
import app.receptor.broker.ui.screens.rememberGrantActions
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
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

    val up: () -> Unit = { nav.pop() }
    when (stage) {
        QuestionStep.GIVE_ACCESS -> when (question.ability) {
            AbilityId.FILES -> ChoosePhotos(app, agent.agentName, up) { ask(FirstQuestion.HELP_ME_CHOOSE) }
            AbilityId.HEALTH -> AllowAccess(app, tick, AskedAccess.STEPS, question, agent.agentName, up, ::ask)
            else -> AllowAccess(app, tick, AskedAccess.SCREEN_TIME, question, agent.agentName, up, ::ask)
        }
        QuestionStep.CHECK_DAYS -> {
            if (!LocalIsPreviewBeneath.current) LaunchedEffect(question) {
                hasEnough = BrokerLog.catchAndRecordFailureRethrowingCancellation("Recent days could not be counted") {
                    hasEnoughDays(app, question.healthType.orEmpty())
                }.getOrDefault(true)
            }
            SetupPage(stringResource(R.string.setup_days_checking_title), up, buttons = {}) { WorkingRow(stringResource(R.string.setup_days_checking)) }
        }
        else -> OtherQuestions(app, tick, stringResource(R.string.setup_days_title), stringResource(R.string.setup_days_line, HealthDayNotes.ENOUGH_DAYS), question, up, ::ask)
    }
}

@Composable
private fun ChoosePhotos(app: BrokerApp, agent: String, onUp: () -> Unit, onConnectWithout: () -> Unit) {
    val folder = rememberItemPicker(app, cameraFolder) { app.sharedFiles.owner.addItem(it) }
    val photos = rememberPhotoPicker(app) { app.sharedFiles.owner.addPhotos(it) }
    AccessPage(stringResource(R.string.setup_photos_title), agent, R.string.setup_photos_without, onUp, onConnectWithout, buttons = {
        FilledButton(stringResource(R.string.setup_photos_folder), folder.pickFolder, Modifier.fillMaxWidth())
        QuietButton(stringResource(R.string.setup_photos_single), photos.pick)
    }) {
        Para(stringResource(R.string.setup_photos_line))
        PickFailure(folder.outcome)
        PickFailure(photos.outcome)
    }
}

@Composable
private fun AllowAccess(app: BrokerApp, tick: Long, access: AskedAccess, question: FirstQuestion, agent: String, onUp: () -> Unit, onAsk: (FirstQuestion) -> Unit) {
    val resumed = rememberResumeCount()
    val actions = rememberGrantActions(app)
    var isGuided by rememberSaveable { mutableStateOf(false) }
    var isChoosing by rememberSaveable { mutableStateOf(false) }
    val step = access.toStep(question)
    val isRefused = actions.wasTried(access.kind)
    val isHealthRefused = isRefused && access.kind == GrantKind.HEALTH_CONNECT
    LaunchedEffect(resumed, isHealthRefused) {
        val wanted = step.permissions.toSet()
        if (isHealthRefused && Abilities.listHeldHealthPermissions(app).containsAll(wanted)) addHealthChosen(app, wanted)
    }
    BackHandler(enabled = isChoosing && !LocalIsPreviewBeneath.current) { isChoosing = false }
    if (isChoosing) return OtherQuestions(app, tick, stringResource(R.string.setup_another_question), null, question, { isChoosing = false }, onAsk)
    AccessPage(
        stringResource(if (isRefused) access.off else access.title), agent, access.without, onUp, { onAsk(FirstQuestion.HELP_ME_CHOOSE) },
        buttons = {
            FilledButton(
                stringResource(if (isRefused) access.open else access.agree),
                { if (isHealthRefused) actions.openHealthSettings() else actions.request(step, isDisclosed = true) },
                Modifier.fillMaxWidth(),
            )
            if (isRefused) QuietButton(stringResource(R.string.setup_another_question), { isChoosing = true })
        },
    ) {
        if (isRefused) Para(stringResource(access.offHow))
        if (isRefused && access.kind.canBeRestricted && actions.canGuideAgain(access.kind)) {
            QuietButton(stringResource(R.string.setup_usage_greyed), { isGuided = true }, edge = QuietEdge.START)
        }
        access.disclosure.forEach { Para(stringResource(it), top = Dimens.labelGap) }
        if (!isRefused) Para(stringResource(access.how), top = Dimens.itemGap)
    }
    if (isGuided) {
        val facts = remember(tick, resumed) { Abilities.getGrantFacts(app) }
        RestrictedAccessGuide(access.kind, facts, actions, isDisclosed = true) { isGuided = false }
    }
}

@Composable
private fun AccessPage(
    title: String, agent: String, @StringRes without: Int, onUp: () -> Unit, onConnectWithout: () -> Unit,
    buttons: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit,
) {
    SetupPage(title, onUp, buttons = {
        buttons()
        QuietButton(stringResource(without), onConnectWithout)
    }) {
        Gap(Dimens.labelGap)
        content()
        Para(stringResource(R.string.setup_share_next, agent), top = Dimens.itemGap)
    }
}

@Composable
private fun OtherQuestions(app: BrokerApp, tick: Long, title: String, line: String?, question: FirstQuestion, onUp: () -> Unit, onAsk: (FirstQuestion) -> Unit) {
    val others = remember(tick, question) { FirstQuestion.listOffered(Abilities.listAvailable(app)) - question + FirstQuestion.HELP_ME_CHOOSE }
    SetupPage(title, onUp, buttons = {}) {
        if (line == null) Gap(Dimens.labelGap)
        else {
            Para(line)
            SectionLabel(stringResource(R.string.setup_another_question))
        }
        Group {
            others.forEach { other -> item { ListRow(other.title, onClick = { onAsk(other) }) } }
        }
    }
}
