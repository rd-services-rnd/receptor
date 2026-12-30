package app.receptor.broker.ui.screens.setup

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.ui.SetupTopBar
import app.receptor.broker.ui.screens.setup.scenes.Scenes
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.control.QuietLinks
import app.receptor.uikit.drawing.SceneDrawing
import app.receptor.uikit.drawing.getDrawingHeight
import app.receptor.uikit.page.BarAction
import app.receptor.uikit.page.Card
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.PageMarks
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SpreadPage
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import kotlinx.coroutines.launch
import receptor.core.cli.health.HealthDayNotes
import receptor.core.connect.FirstQuestion

@Composable
internal fun QuestionPage(app: BrokerApp, tick: Long, onUp: (() -> Unit)?, onAsk: (FirstQuestion) -> Unit, onSeeEverything: () -> Unit, onSignIn: (() -> Unit)?) {
    val resumed = rememberResumeCount()
    val questions = remember(tick, resumed) { FirstQuestion.listOffered(Abilities.listAvailable(app)) }
    val pager = rememberPagerState(initialPage = questions.indexOf(app.prefs.firstQuestion).coerceAtLeast(0)) { questions.size }
    val shown = questions.getOrNull(pager.currentPage)
    SpreadPage(
        stringResource(R.string.setup_question_title),
        bar = { isScrolled -> SetupTopBar(onUp, onSignIn?.let { BarAction(label = stringResource(R.string.setup_sign_in), onClick = it) }, isScrolled) },
        actions = {
            shown?.let { FilledButton(stringResource(R.string.setup_question_start), { onAsk(it) }, Modifier.fillMaxWidth()) }
            QuietLinks {
                HelpMeChoose(isMain = shown == null) { onAsk(FirstQuestion.HELP_ME_CHOOSE) }
                QuietButton(stringResource(R.string.setup_see_everything), onSeeEverything, edge = QuietEdge.START)
            }
        },
    ) {
        Para(stringResource(R.string.setup_question_lead))
        if (shown == null) return@SpreadPage
        val scope = rememberCoroutineScope()
        var tallestPx by remember(questions, LocalDensity.current, LocalConfiguration.current) { mutableIntStateOf(0) }
        val tallest = with(LocalDensity.current) { tallestPx.toDp() }
        Gap(Dimens.inset)
        HorizontalPager(pager, pageSpacing = Dimens.stackGap, beyondViewportPageCount = questions.size) { page ->
            QuestionCard(
                questions[page], stringResource(R.string.setup_question_position, page + 1, questions.size),
                Modifier.onSizeChanged { tallestPx = maxOf(tallestPx, it.height) }.heightIn(min = tallest),
            )
        }
        PageMarks(
            pager.currentPage, questions.size,
            stringResource(R.string.setup_question_previous), stringResource(R.string.setup_question_following),
        ) { scope.launch { pager.animateScrollToPage(it) } }
    }
}

@Composable
private fun HelpMeChoose(isMain: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.setup_help_me_choose)
    if (isMain) FilledButton(label, onClick, Modifier.fillMaxWidth()) else QuietButton(label, onClick, edge = QuietEdge.START)
}

@Composable
private fun QuestionCard(question: FirstQuestion, position: String, modifier: Modifier) {
    Card(
        modifier.semantics(mergeDescendants = true) { stateDescription = position },
        picture = Scenes.findFor(question)?.let { scene -> { SceneDrawing(scene, Modifier.fillMaxWidth().height(getDrawingHeight(Dimens.drawingHero))) } },
    ) {
        Text(question.title, style = ReceptorTheme.type.title, color = ReceptorTheme.colors.text)
        Gap(Dimens.labelGap)
        Text(question.toNeeds(), style = ReceptorTheme.type.small, color = ReceptorTheme.colors.text2)
    }
}

@Composable
private fun FirstQuestion.toNeeds(): String = when (this) {
    FirstQuestion.RECENT_PETS -> stringResource(R.string.setup_question_needs_photos)
    FirstQuestion.RECENT_STEPS -> stringResource(R.string.setup_question_needs_days, HealthDayNotes.ENOUGH_DAYS)
    FirstQuestion.SCREEN_TIME -> stringResource(R.string.setup_question_needs_usage)
    FirstQuestion.HELP_ME_CHOOSE -> ""
}
