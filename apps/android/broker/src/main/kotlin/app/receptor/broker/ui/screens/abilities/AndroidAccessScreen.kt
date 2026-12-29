package app.receptor.broker.ui.screens.abilities

import app.receptor.uikit.control.Pill
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.control.TonalButton
import app.receptor.uikit.page.Card
import app.receptor.uikit.page.EmptyState
import app.receptor.uikit.page.FieldList
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.broker.ui.*

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import receptor.core.abilities.AbilityId
import receptor.core.abilities.AbilityStatus
import receptor.core.abilities.GrantFlow
import receptor.core.abilities.GrantKind
import receptor.core.abilities.GrantStep
import receptor.core.abilities.PartGrant
import receptor.core.features.Feature
import receptor.core.modules.ModuleInterface
import receptor.core.toAndList
import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.R
import app.receptor.broker.risk.Risks
import app.receptor.broker.BrokerApp
import app.receptor.broker.ui.screens.AskShellToReportWhileChecking
import app.receptor.broker.ui.screens.RestrictedAccessSteps
import app.receptor.broker.ui.screens.findAccessApp
import app.receptor.broker.ui.screens.module.findHandlerLabel
import app.receptor.broker.ui.screens.openAccess
import app.receptor.broker.ui.screens.rememberGrantActions
import app.receptor.broker.ui.screens.rememberPhoneAbilitySwitches

@Composable
fun AndroidAccessScreen(app: BrokerApp, nav: Nav, id: AbilityId, tick: Long) {
    val resumed = rememberResumeCount()
    val facts = remember(tick, resumed) { Abilities.getGrantFacts(app) }
    val a = Abilities.listFor(facts).find { it.id == id }
    if (a == null) {
        LaunchedEffect(Unit) { nav.pop() }
        return
    }
    val c = ReceptorTheme.colors
    val context = LocalContext.current
    val asker = rememberPermissionAsker(app)
    val on = remember(tick, resumed) { app.prefs.isAbilityOn(id) }
    val grants = remember(facts, a) { Abilities.toGrants(facts, a) }
    val state = remember(tick, resumed) { Abilities.state(app, a, facts) }
    val granted = remember(grants) { grants.map { it == PartGrant.GRANTED } }
    var flow by rememberSaveable(stateSaver = GrantFlowSaver) { mutableStateOf<GrantFlow>(GrantFlow.Idle) }
    val agents = remember(tick, resumed) { OwnerPermissions.listAgents(app) }
    val phoneSwitches = rememberPhoneAbilitySwitches(app, agents, asker = asker)

    fun started(waitsForShellReport: Boolean = false) { flow = flow.toStarted(granted.count { it }, resumed, waitsForShellReport) }

    val actions = rememberGrantActions(app) { step ->
        if (step.kind != GrantKind.HEALTH_CONNECT && step.kind != GrantKind.INSTALL_SHELL) started(step.kind.isHeldByShell)
    }

    LaunchedEffect(granted, flow, resumed) {
        when (flow.toOutcome(granted.count { it }, app.prefs.isAbilityOn(id), resumed)) {
            GrantFlow.Outcome.WAIT -> Unit
            GrantFlow.Outcome.SAVE_CHOICE_ON -> { flow = GrantFlow.Idle; phoneSwitches.change(id, true) }
            GrantFlow.Outcome.REFRESH_SCREENS -> { flow = GrantFlow.Idle; app.changed() }
            GrantFlow.Outcome.GIVE_UP -> flow = GrantFlow.Idle
        }
    }
    AskShellToReportWhileChecking(app, grants.any { it == PartGrant.UNKNOWN }, resumed)

    fun allow(part: Abilities.Part) {
        val step = Abilities.toStep(part, facts)
        actions.request(step)
    }

    Page(stringResource(R.string.abilities_androids_access), nav) {
        Gap(Dimens.labelGap)
        if (state == AbilityStatus.NOT_ON_THIS_PHONE) {
            EmptyState(stringResource(R.string.abilities_no_health_connect))
            return@Page
        }
        when (Abilities.toStillHeld(a, on, granted)) {
            Abilities.StillHeld.NOTHING -> Unit
            Abilities.StillHeld.BY_RECEPTOR -> StillHeldNotice(buildStillListedText(Abilities.listHeldParts(a, granted).map { stringResource(it.name) }, context::getStringWithArgs), R.string.abilities_remove_there_too) {
                openPageToRemoveReceptorAccess(context, a)
            }
            Abilities.StillHeld.BY_TEXTS -> {
                val (module, other) = Abilities.listHeldParts(a, granted).partition { it.feature == Feature.TEXT_MESSAGES }
                val provider = findHandlerLabel(ModuleInterface.Standard.TEXTS.version, app.modules.listInstalled())
                if (provider != null) {
                    val names = module.map { stringResource(it.name) }
                    StillHeldNotice(buildStillListedText(names, context::getStringWithArgs, provider),
                        R.string.abilities_open_permissions) { actions.openTextsAppInfo() }
                }
                if (other.isNotEmpty()) {
                    StillHeldNotice(buildStillListedText(other.map { stringResource(it.name) }, context::getStringWithArgs),
                        R.string.abilities_remove_there_too) { openPageToRemoveReceptorAccess(context, a) }
                }
            }
            Abilities.StillHeld.BY_SHELL -> StillHeldNotice(stringResource(R.string.abilities_files_still_on), R.string.abilities_files_remove_in_android) {
                openAppInfo(context, BrokerApp.FRONT_SHELL_PACKAGE)
            }
        }

        when (id) {
            AbilityId.SCREEN, AbilityId.NOTIFICATIONS, AbilityId.USAGE -> {
                val part = a.parts.first()
                val page = stringResource(part.name)
                if (!granted[0]) {
                    val target = actions.findAccessApp(Abilities.toKind(part).grantKind) ?: return@Page
                    SectionLabel(stringResource(R.string.abilities_to_turn_on))
                    Card {
                        RestrictedAccessSteps(
                            partName = page,
                            target = target,
                            isGranted = granted[0],
                            onOpenPage = { allow(part) },
                            onStartAppInfo = { actions.requestRestrictedSettings(Abilities.toKind(part).grantKind) },
                        )
                    }
                }
                if (granted[0]) PartsGroup(a, granted, { false }) { allow(it) }
            }
            AbilityId.HEALTH -> HealthSection(facts, on, asker) { actions.request(GrantStep(GrantKind.HEALTH_CONNECT)) }
            AbilityId.FILES -> {
                if (!facts.isShellInstalled) {
                    Para(stringResource(R.string.abilities_shell_missing), quiet = true)
                    Gap(Dimens.itemGap)
                    TonalButton(stringResource(R.string.common_download), { actions.request(GrantStep.INSTALL_SHELL) }, Modifier.fillMaxWidth())
                } else {
                    Group {
                        a.parts.forEachIndexed { i, p ->
                            item {
                                val status = when {
                                    grants[i] == PartGrant.UNKNOWN -> R.string.abilities_not_known_yet
                                    granted[i] -> R.string.abilities_allowed
                                    p.isOptional -> R.string.abilities_not_allowed_optional
                                    else -> R.string.abilities_not_allowed
                                }
                                ListRow(
                                    stringResource(p.name),
                                    subtitle = stringResource(status),
                                    trailing = when {
                                        grants[i] == PartGrant.UNKNOWN -> Trailing.Pill(stringResource(R.string.grants_check_again), onClick = actions::checkShell)
                                        granted[i] -> null
                                        else -> Trailing.Pill(stringResource(if (p.special != null) R.string.abilities_open else R.string.abilities_allow)) { allow(p) }
                                    },
                                )
                            }
                        }
                    }
                }
            }
            else -> PartsGroup(
                a, granted, { actions.isBlocked(Abilities.toStep(it, facts)) }, { actions.buttonLabel(Abilities.toStep(it, facts)) },
            ) { allow(it) }
        }

        val reads = stringResource(R.string.abilities_reads) to stringResource(a.reads)
        val acts = a.acts?.let { stringResource(R.string.abilities_acts) to stringResource(it) }
        val asks = a.asks?.let { stringResource(R.string.abilities_asks_you) to stringResource(it) }
        LearnMore {
            Card { FieldList(listOfNotNull(reads, acts, asks)) }
            if (id == AbilityId.FILES) {
                Para(stringResource(R.string.abilities_shell_internet), quiet = true, top = Dimens.labelGap)
                Para(stringResource(R.string.abilities_all_files_note), quiet = true, top = Dimens.unit)
            }
            if (id == AbilityId.HEALTH && Risks.Switch.PERMISSIONS in Risks.listOffered(app)) {
                Para(stringResource(R.string.abilities_health_learn_more, Risks.Switch.PERMISSIONS.title), quiet = true, top = Dimens.labelGap)
            }
        }
    }
}

private fun openPageToRemoveReceptorAccess(context: Context, a: Abilities.Ability) {
    val accessPart = a.parts.firstOrNull { it.special != null }
    if (accessPart == null) openAppInfo(context) else openAccess(context, Abilities.toKind(accessPart).grantKind)
}

internal fun buildStillListedText(
    heldPartNames: List<String>,
    getText: (Int, List<Any>) -> String,
    appLabel: String = getText(R.string.common_receptor, emptyList()),
): String = getText(R.string.abilities_still_listed, listOf(heldPartNames.toAndList(), appLabel))

@Composable
private fun StillHeldNotice(line: String, @StringRes button: Int, onRemove: () -> Unit) {
    Para(line, quiet = true, top = Dimens.labelGap)
    Box(Modifier.fillMaxWidth()) {
        QuietButton(stringResource(button), onRemove, edge = QuietEdge.START)
    }
}

@Composable
private fun PartsGroup(
    a: Abilities.Ability,
    granted: List<Boolean>,
    isBlocked: (Abilities.Part) -> Boolean,
    buttonLabel: (Abilities.Part) -> Int = { R.string.abilities_allow },
    allow: (Abilities.Part) -> Unit,
) {
    Group {
        a.parts.forEachIndexed { i, p ->
            item {
                ListRow(
                    stringResource(p.name),
                    subtitle = stringResource(when {
                        granted[i] -> R.string.abilities_allowed
                        p.isOptional -> R.string.abilities_not_allowed_optional
                        else -> R.string.abilities_not_allowed
                    }),
                    trailing = if (granted[i]) null else Trailing.Pill(
                        stringResource(when {
                            isBlocked(p) -> R.string.abilities_open_permissions
                            p.special != null -> R.string.abilities_open
                            else -> buttonLabel(p)
                        }),
                    ) { allow(p) },
                )
            }
        }
    }
    if (a.parts.indices.any { !granted[it] && isBlocked(a.parts[it]) }) {
        Para(stringResource(R.string.abilities_wont_ask_again), quiet = true, top = Dimens.labelGap)
    }
}
