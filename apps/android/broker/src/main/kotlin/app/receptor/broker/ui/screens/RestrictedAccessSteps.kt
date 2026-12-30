package app.receptor.broker.ui.screens

import app.receptor.uikit.R as KitR
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.GrantFacts
import app.receptor.broker.R
import app.receptor.uikit.sheet.ConfirmSheet
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Step
import app.receptor.uikit.page.Steps
import app.receptor.broker.ui.getStringWithArgs
import receptor.core.abilities.GrantKind
import receptor.core.abilities.PartGrant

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
internal fun RestrictedAccessGuide(kind: GrantKind, facts: GrantFacts, actions: GrantActions, onDismiss: () -> Unit) {
    val restricted = Abilities.findRestrictedPart(facts.features, kind) ?: return
    RestrictedAccessSheet(
        target = actions.findAccessApp(kind) ?: return,
        abilityTitle = stringResource(restricted.ability.title),
        partName = stringResource(restricted.part.name),
        isGranted = Abilities.toGrant(facts, restricted.part) == PartGrant.GRANTED,
        onStartAppInfo = { actions.requestRestrictedSettings(kind) },
        onOpenPage = { actions.request(Abilities.toStep(restricted.part, facts)) },
        onDismiss = onDismiss,
    )
}

@Composable
private fun RestrictedAccessSheet(
    abilityTitle: String,
    partName: String,
    target: AccessApp,
    isGranted: Boolean,
    onOpenPage: () -> Unit,
    onStartAppInfo: () -> Unit,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(isGranted) {
        if (isGranted) onDismiss()
    }
    ConfirmSheet(
        title = abilityTitle,
        action = null,
        onDismiss = onDismiss,
        dismissText = stringResource(KitR.string.common_close),
    ) {
        Gap(Dimens.itemGap)
        RestrictedAccessSteps(partName, target, isGranted, onOpenPage, onStartAppInfo)
    }
}
