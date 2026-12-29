package app.receptor.broker.ui.screens.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.ui.screens.SetupPage
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.page.BarAction
import app.receptor.uikit.page.Card
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Para
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Icon
import app.receptor.uikit.theme.ReceptorShapes
import app.receptor.uikit.theme.ReceptorTheme
import receptor.core.cli.health.HealthDayNotes
import receptor.core.connect.FirstQuestion

@Composable
internal fun QuestionPage(app: BrokerApp, tick: Long, onUp: (() -> Unit)?, onAsk: (FirstQuestion) -> Unit, onSeeEverything: () -> Unit, onSignIn: () -> Unit) {
    val resumed = rememberResumeCount()
    val questions = remember(tick, resumed) { FirstQuestion.listOffered(Abilities.listAvailable(app)) }
    val pager = rememberPagerState(initialPage = questions.indexOf(app.prefs.firstQuestion).coerceAtLeast(0)) { questions.size }
    val shown = questions.getOrNull(pager.currentPage)
    SetupPage(
        stringResource(R.string.setup_question_title), onUp,
        action = BarAction(label = stringResource(R.string.setup_sign_in), onClick = onSignIn),
        buttons = {
            shown?.let { FilledButton(stringResource(R.string.setup_question_start), { onAsk(it) }, Modifier.fillMaxWidth()) }
            HelpMeChoose(isMain = shown == null) { onAsk(FirstQuestion.HELP_ME_CHOOSE) }
            QuietButton(stringResource(R.string.setup_see_everything), onSeeEverything)
            Para(stringResource(R.string.setup_question_next), quiet = true)
        },
    ) {
        Para(stringResource(if (shown == null) R.string.setup_question_lead else R.string.setup_question_lead_swipe))
        Gap(Dimens.section)
        if (shown == null) return@SetupPage
        HorizontalPager(pager, pageSpacing = Dimens.stackGap) { page ->
            QuestionCard(app, questions[page], stringResource(R.string.setup_question_position, page + 1, questions.size))
        }
        Gap()
        PageDots(pager.currentPage, questions.size)
    }
}

@Composable
private fun HelpMeChoose(isMain: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.setup_help_me_choose)
    if (isMain) FilledButton(label, onClick, Modifier.fillMaxWidth()) else QuietButton(label, onClick)
}

@Composable
private fun QuestionCard(app: BrokerApp, question: FirstQuestion, position: String) {
    val ability = question.ability?.let { Abilities.find(it, app.features) } ?: return
    Card(Modifier.heightIn(min = Dimens.questionCard).semantics(mergeDescendants = true) { stateDescription = position }) {
        Icon(ability.icon, tint = ReceptorTheme.colors.accent)
        Gap(Dimens.itemGap)
        Text(question.title, style = ReceptorTheme.type.title, color = ReceptorTheme.colors.text)
        Gap(Dimens.labelGap)
        Text(stringResource(R.string.setup_question_uses, stringResource(ability.title)), style = ReceptorTheme.type.small, color = ReceptorTheme.colors.text2)
        if (question.healthType != null) {
            Text(stringResource(R.string.setup_question_days, HealthDayNotes.ENOUGH_DAYS), style = ReceptorTheme.type.small, color = ReceptorTheme.colors.text2)
        }
    }
}

@Composable
private fun PageDots(current: Int, count: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        repeat(count) { page ->
            val colour = if (page == current) ReceptorTheme.colors.accent else ReceptorTheme.colors.edge
            Box(Modifier.padding(horizontal = Dimens.unit).size(Dimens.pageDot).clip(ReceptorShapes.full).background(colour))
        }
    }
}
