package app.receptor.broker.ui.screens.abilities

import app.receptor.uikit.R as KitR
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.BrokerApp
import app.receptor.broker.abilities.GrantStepText
import app.receptor.broker.R
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.page.Gap
import app.receptor.broker.ui.Nav
import app.receptor.uikit.page.Para
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.uikit.sheet.rememberResumeCount
import receptor.core.abilities.GrantKind
import receptor.core.abilities.GrantWalk
import app.receptor.broker.ui.screens.AskShellToReportWhileChecking
import app.receptor.broker.ui.screens.SetupPage
import app.receptor.broker.ui.screens.SetupPart
import app.receptor.broker.ui.screens.RestrictedAccessGuide
import app.receptor.broker.ui.screens.findAccessApp
import app.receptor.broker.ui.screens.rememberGrantActions

@Composable
fun GrantWalkScreen(app: BrokerApp, nav: Nav, tick: Long) {
    GrantWalkPages(app, tick, progress = null, onUp = { nav.pop() }, onEnd = { nav.pop() }) { isAllSet ->
        WalkDone(isAllSet, onUp = { nav.pop() }, onDone = { nav.pop() })
    }
}

@Composable
internal fun GrantWalkSetup(app: BrokerApp, tick: Long, onUp: (() -> Unit)?, onEnd: () -> Unit) {
    GrantWalkPages(app, tick, SetupPart.THIS_PHONE, onUp, onEnd) {
        LaunchedEffect(Unit) { onEnd() }
    }
}

@Composable
private fun GrantWalkPages(
    app: BrokerApp,
    tick: Long,
    progress: SetupPart?,
    onUp: (() -> Unit)?,
    onEnd: () -> Unit,
    done: @Composable (isAllSet: Boolean) -> Unit,
) {
    val actions = rememberGrantActions(app)
    val resumed = rememberResumeCount()
    var seen by rememberSaveable { mutableStateOf(listOf<String>()) }
    var skipped by rememberSaveable { mutableStateOf(listOf<String>()) }
    var guided by rememberSaveable { mutableStateOf<GrantKind?>(null) }
    val facts = remember(tick, resumed) { Abilities.getGrantFacts(app) }
    val chosen = remember(tick, resumed) { Abilities.listChosen(app) }
    val plan = remember(facts, chosen) { Abilities.planGrants(facts, chosen) }
    val isAllSet = remember(facts, chosen) { GrantWalk.isAllSet(Abilities.listChosenStatuses(facts, chosen)) }
    val isChecking = remember(facts, chosen) { Abilities.isCheckingAccess(facts, chosen) }
    val walk = GrantWalk.build(plan, toKinds(seen), toKinds(skipped), isChecking)
    LaunchedEffect(walk.seen) { seen = walk.seen.map { it.name } }
    AskShellToReportWhileChecking(app, walk is GrantWalk.Checking, resumed)
    when (walk) {
        is GrantWalk.Done -> done(isAllSet)
        is GrantWalk.Checking -> WalkChecking(progress, onUp, onCheck = actions::checkShell, onSkip = onEnd)
        is GrantWalk.AtStep -> WalkStep(
            walk,
            progress,
            onUp,
            accessApp = walk.step.kind.takeIf { it.canBeRestricted }?.let(actions::findAccessApp)?.label,
            isBlocked = actions.isBlocked(walk.step),
            onAllow = { actions.request(walk.step) { guided = walk.step.kind } },
            onSkip = { skipped = skipped + walk.step.kind.name },
        )
    }
    guided?.let { kind ->
        RestrictedAccessGuide(kind, facts, actions) { guided = null }
    }
}

private fun toKinds(names: List<String>): Set<GrantKind> = names.mapNotNull(GrantKind::find).toSet()

@Composable
private fun WalkStep(
    walk: GrantWalk.AtStep,
    progress: SetupPart?,
    onUp: (() -> Unit)?,
    accessApp: String?,
    isBlocked: Boolean,
    onAllow: () -> Unit,
    onSkip: () -> Unit,
) {
    val context = LocalContext.current
    val text = GrantStepText.toText(walk.step, isBlocked)
    val line = if (walk.step.kind == GrantKind.ACCESSIBILITY) accessApp?.let { stringResource(text.line, it) }
        else text.buildLine(context::getStringWithArgs)
    WalkPage(progress, onUp, buttons = {
        FilledButton(stringResource(text.button), onAllow, Modifier.fillMaxWidth())
        QuietButton(stringResource(R.string.grants_skip), onSkip, Modifier.fillMaxWidth())
    }) {
        Para(stringResource(R.string.grants_progress, walk.position, walk.total), quiet = true)
        Gap(Dimens.labelGap)
        WalkHeading(stringResource(text.title))
        if (line != null) Para(line, top = Dimens.labelGap)
    }
}

@Composable
private fun WalkChecking(progress: SetupPart?, onUp: (() -> Unit)?, onCheck: () -> Unit, onSkip: () -> Unit) {
    WalkPage(progress, onUp, buttons = {
        FilledButton(stringResource(R.string.grants_check_again), onCheck, Modifier.fillMaxWidth())
        QuietButton(stringResource(R.string.grants_skip), onSkip, Modifier.fillMaxWidth())
    }) { WalkHeading(stringResource(R.string.grants_checking_title)) }
}

@Composable
private fun WalkDone(isAllSet: Boolean, onUp: () -> Unit, onDone: () -> Unit) {
    WalkPage(progress = null, onUp, buttons = { FilledButton(stringResource(KitR.string.common_done), onDone, Modifier.fillMaxWidth()) }) {
        WalkHeading(stringResource(if (isAllSet) R.string.grants_done_title else R.string.grants_left_title))
        if (!isAllSet) Para(stringResource(R.string.grants_left_line, stringResource(R.string.common_abilities)), top = Dimens.labelGap)
    }
}

@Composable
private fun WalkPage(progress: SetupPart?, onUp: (() -> Unit)?, buttons: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
    SetupPage(stringResource(R.string.mode_finish), progress, onUp, buttons) {
        Gap(Dimens.labelGap)
        content()
    }
}

@Composable
private fun WalkHeading(text: String) {
    Text(
        text,
        modifier = Modifier.padding(horizontal = Dimens.unit).semantics { heading() },
        style = ReceptorTheme.type.title,
        color = ReceptorTheme.colors.text,
    )
}
