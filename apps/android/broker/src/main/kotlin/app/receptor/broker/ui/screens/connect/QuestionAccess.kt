package app.receptor.broker.ui.screens.connect

import app.receptor.uikit.sheet.Sheet
import app.receptor.uikit.sheet.SheetTitle
import android.net.Uri
import android.provider.DocumentsContract
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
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
import app.receptor.broker.ui.screens.abilities.addHealthChosen
import app.receptor.broker.ui.screens.files.PickFailure
import app.receptor.broker.ui.screens.files.rememberItemPicker
import app.receptor.broker.ui.screens.files.rememberPhotoPicker
import app.receptor.broker.ui.screens.rememberGrantActions
import app.receptor.broker.ui.screens.setup.scenes.Scenes
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.control.QuietLinks
import app.receptor.uikit.drawing.Scene
import app.receptor.uikit.drawing.SceneDrawing
import app.receptor.uikit.drawing.hasRoomForRowDrawings
import app.receptor.uikit.page.DecisionPage
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.ShortPage
import app.receptor.uikit.page.WorkingRow
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.Icon
import app.receptor.uikit.theme.ReceptorTheme
import receptor.core.abilities.AbilityId
import receptor.core.abilities.GrantKind
import receptor.core.cli.health.HealthDayNotes
import receptor.core.connect.ConnectStep
import receptor.core.connect.DaysCheck
import receptor.core.connect.FirstQuestion
import receptor.core.connect.QuestionStep

private val cameraFolder: Uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:DCIM/Camera")

private val enoughDaysSaver = Saver<DaysCheck?, Boolean>(save = { days -> days?.hasEnough?.takeIf { it } }, restore = { DaysCheck(0, it) })

internal class AskedQuestion(val question: FirstQuestion?, val step: QuestionStep, val visit: Int, val onDaysChecked: (DaysCheck) -> Unit)

@Composable
internal fun rememberAskedQuestion(app: BrokerApp, tick: Long): AskedQuestion {
    val resumed = rememberResumeCount()
    val question = findPendingQuestion(app)
    val hasAccess = remember(tick, resumed, question) { SignInOffer.find(app) != null }
    var days by rememberSaveable(question, stateSaver = enoughDaysSaver) { mutableStateOf(null) }
    return AskedQuestion(question, QuestionStep.decide(question, hasAccess, days, resumed), resumed) { days = it }
}

@Composable
internal fun OrQuestionAccess(app: BrokerApp, nav: Nav, tick: Long, content: @Composable () -> Unit) {
    val asked = rememberAskedQuestion(app, tick)
    if (asked.step == QuestionStep.READY) return content()
    QuestionAccess(app, tick, asked, onUp = { nav.pop() }) { next ->
        app.prefs.changeSetupPlace { it.asking(next) }
        app.changed()
    }
}

@Composable
internal fun QuestionAccess(app: BrokerApp, tick: Long, asked: AskedQuestion, onUp: () -> Unit, onAsk: (FirstQuestion) -> Unit) {
    val question = asked.question ?: return
    when (asked.step) {
        QuestionStep.GIVE_ACCESS -> when (question.ability) {
            AbilityId.FILES -> ChoosePhotos(app, onUp) { onAsk(FirstQuestion.HELP_ME_CHOOSE) }
            AbilityId.HEALTH -> AllowAccess(app, tick, AskedAccess.STEPS, question, onUp, onAsk)
            else -> AllowAccess(app, tick, AskedAccess.SCREEN_TIME, question, onUp, onAsk)
        }
        QuestionStep.CHECK_DAYS -> {
            if (!LocalIsPreviewBeneath.current) LaunchedEffect(question, asked.visit) {
                val hasEnough = BrokerLog.catchAndRecordFailureRethrowingCancellation("Recent days could not be counted") {
                    hasEnoughDays(app, question.healthType.orEmpty())
                }.getOrDefault(true)
                asked.onDaysChecked(DaysCheck(asked.visit, hasEnough))
            }
            DecisionPage(stringResource(R.string.setup_days_checking_title), onUp, actions = {}) { WorkingRow(stringResource(R.string.setup_days_checking)) }
        }
        else -> TooFewDays(app, tick, question, onUp, onAsk)
    }
}

@Composable
private fun ChoosePhotos(app: BrokerApp, onUp: () -> Unit, onConnectWithout: () -> Unit) {
    val folder = rememberItemPicker(app, cameraFolder) { app.sharedFiles.owner.addItem(it) }
    val photos = rememberPhotoPicker(app) { app.sharedFiles.owner.addPhotos(it) }
    DecisionPage(stringResource(R.string.setup_photos_title), onUp, actions = {
        QuietButton(stringResource(R.string.setup_photos_without), onConnectWithout, edge = QuietEdge.START)
    }) {
        PickFailure(folder.outcome)
        PickFailure(photos.outcome)
        Gap(Dimens.inset)
        Group {
            item { PhotoChoice(R.string.setup_photos_folder, R.string.setup_photos_folder_line, Scenes.folder, R.drawable.ic_folder, folder.pickFolder) }
            item { PhotoChoice(R.string.setup_photos_single, null, Scenes.picked, Glyphs.photo, photos.pick) }
        }
    }
}

@Composable
private fun PhotoChoice(@StringRes title: Int, @StringRes scope: Int?, scene: Scene, icon: Int, onClick: () -> Unit) {
    val hasDrawing = hasRoomForRowDrawings()
    ListRow(
        stringResource(title),
        leading = { if (hasDrawing) SceneDrawing(scene, Modifier.size(Dimens.rowDrawing)) else Icon(icon) },
        below = scope?.let { { Text(stringResource(it), style = ReceptorTheme.type.body) } },
        onClick = onClick,
    )
}

@Composable
private fun AllowAccess(app: BrokerApp, tick: Long, access: AskedAccess, question: FirstQuestion, onUp: () -> Unit, onAsk: (FirstQuestion) -> Unit) {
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
    AccessPage(
        stringResource(if (isRefused) access.off else access.title), access.without, isShort = isHealthRefused, onUp, { onAsk(FirstQuestion.HELP_ME_CHOOSE) },
        onAnother = if (isRefused) { { isChoosing = true } } else null,
        button = {
            FilledButton(
                stringResource(if (isRefused) access.open else access.agree),
                { if (isHealthRefused) actions.openHealthSettings() else actions.request(step, isDisclosed = true) },
                Modifier.fillMaxWidth(),
            )
        },
    ) {
        if (!isHealthRefused) {
            Group {
                item {
                    ListRow(
                        stringResource(access.scope ?: access.disclosure), icon = access.icon,
                        below = access.scope?.let { { Text(stringResource(access.disclosure), style = ReceptorTheme.type.body) } },
                    )
                }
            }
            Gap(Dimens.inset)
        }
        Para(stringResource(if (isRefused) access.offHow else access.how))
        if (isRefused && access.kind.canBeRestricted && actions.canGuideAgain(access.kind)) {
            QuietButton(stringResource(R.string.setup_usage_greyed), { isGuided = true }, edge = QuietEdge.START)
        }
        access.alsoTold.forEach { Para(stringResource(it), top = Dimens.labelGap) }
    }
    if (isChoosing) Sheet({ isChoosing = false }) {
        SheetTitle(stringResource(R.string.setup_another_question))
        Gap(Dimens.labelGap)
        rememberOtherQuestions(app, tick, question).forEach { other -> ListRow(other.title, onClick = { onAsk(other) }) }
    }
    if (isGuided) {
        val facts = remember(tick, resumed) { Abilities.getGrantFacts(app) }
        RestrictedAccessGuide(access.kind, facts, actions, isDisclosed = true) { isGuided = false }
    }
}

@Composable
private fun AccessPage(
    title: String, @StringRes without: Int, isShort: Boolean, onUp: () -> Unit, onConnectWithout: () -> Unit, onAnother: (() -> Unit)?,
    button: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit,
) {
    val actions: @Composable ColumnScope.() -> Unit = {
        button()
        QuietLinks {
            onAnother?.let { QuietButton(stringResource(R.string.setup_another_question), it, edge = QuietEdge.START) }
            QuietButton(stringResource(without), onConnectWithout, edge = QuietEdge.START)
        }
    }
    if (isShort) ShortPage(title, onUp, actions, content) else DecisionPage(title, onUp, actions, content)
}

@Composable
private fun TooFewDays(app: BrokerApp, tick: Long, question: FirstQuestion, onUp: () -> Unit, onAsk: (FirstQuestion) -> Unit) {
    DecisionPage(stringResource(R.string.setup_days_title), onUp, actions = {}) {
        Para(stringResource(R.string.setup_days_line, HealthDayNotes.ENOUGH_DAYS))
        SectionLabel(stringResource(R.string.setup_another_question))
        val others = rememberOtherQuestions(app, tick, question)
        Group { others.forEach { other -> item { ListRow(other.title, onClick = { onAsk(other) }) } } }
    }
}

@Composable
private fun rememberOtherQuestions(app: BrokerApp, tick: Long, question: FirstQuestion): List<FirstQuestion> =
    remember(tick, question) { FirstQuestion.listOffered(Abilities.listAvailable(app)) - question + FirstQuestion.HELP_ME_CHOOSE }
