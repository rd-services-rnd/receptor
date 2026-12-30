package app.receptor.broker.ui.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.GrantFacts
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Step
import app.receptor.uikit.page.Steps
import app.receptor.uikit.sheet.ConfirmSheet
import app.receptor.uikit.sheet.SheetLead
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import receptor.core.abilities.GrantKind
import receptor.core.abilities.PartGrant
import app.receptor.uikit.R as KitR

internal data class AccessApp(val packageName: String, val label: String)

internal fun findAccessApp(kind: GrantKind, broker: AccessApp, screen: () -> AccessApp?): AccessApp? = when (kind) {
    GrantKind.ACCESSIBILITY -> screen()
    GrantKind.NOTIFICATION_ACCESS, GrantKind.USAGE_ACCESS -> broker
    else -> error("Expected a restricted access step")
}

internal data class RestrictedStepSpec(
    val text: String,
    val action: String?,
    val isDone: Boolean,
    val appInfoPackage: String? = null,
)

internal fun buildRestrictedStepSpecs(
    partName: String,
    target: AccessApp,
    isGranted: Boolean,
    getText: (Int, List<Any>) -> String,
): List<RestrictedStepSpec> = listOf(
    RestrictedStepSpec(
        text = getText(R.string.abilities_step_open_page, listOf(partName, target.label)),
        action = getText(R.string.abilities_open, emptyList()),
        isDone = false,
    ),
    RestrictedStepSpec(
        text = getText(R.string.abilities_restricted_setting, emptyList()),
        action = getText(R.string.abilities_app_info, emptyList()),
        isDone = false,
        appInfoPackage = target.packageName,
    ),
    RestrictedStepSpec(
        text = getText(R.string.abilities_step_go_back, listOf(partName, target.label)),
        action = if (isGranted) null else getText(R.string.abilities_open, emptyList()),
        isDone = isGranted,
    ),
)

internal enum class RestrictedPlace {
    WARNING, APP_INFO, TURN_ON;

    fun next(): RestrictedPlace? = entries.getOrNull(ordinal + 1)

    fun previous(): RestrictedPlace? = entries.getOrNull(ordinal - 1)

    companion object {
        fun start(wasTried: Boolean): RestrictedPlace = if (wasTried) APP_INFO else WARNING
    }
}

@Composable
internal fun RestrictedAccessSteps(
    partName: String,
    target: AccessApp,
    isGranted: Boolean,
    onOpenPage: () -> Unit,
    onStartAppInfo: () -> Unit,
) {
    val context = LocalContext.current
    val specs = buildRestrictedStepSpecs(partName, target, isGranted, context::getStringWithArgs)
    Steps(
        specs.map { spec ->
            Step(
                text = spec.text,
                done = spec.isDone,
                action = spec.action,
                onAction = {
                    if (spec.appInfoPackage == null) onOpenPage()
                    else onStartAppInfo()
                },
            )
        },
    )
}

@Composable
internal fun RestrictedAccessGuide(kind: GrantKind, facts: GrantFacts, actions: GrantActions, isDisclosed: Boolean = false, onDismiss: () -> Unit) {
    val restricted = Abilities.findRestrictedPart(facts.features, kind) ?: return
    val target = actions.findAccessApp(kind) ?: return
    val partName = stringResource(restricted.part.name)
    val isGranted = Abilities.toGrant(facts, restricted.part) == PartGrant.GRANTED
    val context = LocalContext.current
    val resumed = rememberResumeCount()
    var place by rememberSaveable { mutableStateOf(RestrictedPlace.start(actions.wasTried(kind))) }
    var next by rememberSaveable { mutableStateOf<RestrictedPlace?>(null) }
    LaunchedEffect(resumed) {
        next?.let { place = it }
        next = null
    }
    LaunchedEffect(isGranted) { if (isGranted) onDismiss() }
    val spec = buildRestrictedStepSpecs(partName, target, isGranted, context::getStringWithArgs)[place.ordinal]
    val isAppInfo = spec.appInfoPackage != null
    val title = when (place) {
        RestrictedPlace.WARNING -> restricted.ability.title
        RestrictedPlace.APP_INFO -> R.string.abilities_switch_blocked
        RestrictedPlace.TURN_ON -> R.string.abilities_switch_ready
    }
    ConfirmSheet(title = stringResource(title), action = null, onDismiss = onDismiss, dismissText = stringResource(KitR.string.common_close)) {
        SheetLead(spec.text)
        Gap(Dimens.itemGap)
        FilledButton(
            if (isAppInfo) stringResource(R.string.abilities_open_app_info) else stringResource(R.string.abilities_open_named, partName),
            {
                next = place.next()
                if (isAppInfo) actions.requestRestrictedSettings(kind, isDisclosed)
                else actions.request(Abilities.toStep(restricted.part, facts), isDisclosed)
            },
            Modifier.fillMaxWidth(),
        )
        place.previous()?.let { previous ->
            val label = if (isAppInfo) R.string.abilities_no_restricted_option else R.string.abilities_still_restricted
            QuietButton(stringResource(label), { place = previous }, edge = QuietEdge.START)
        }
    }
}
