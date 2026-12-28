package app.receptor.broker.ui.screens.abilities

import app.receptor.broker.modules.InstalledModule
import receptor.core.modules.ModuleDeclarationLimits
import receptor.core.modules.ModuleQuote
import receptor.core.policy.RiskyAbilityId

internal fun InstalledModule.listRiskTitles(): Map<RiskyAbilityId, String> =
    listApprovedSwitches().associate { it.ability to ModuleQuote.singleLine(it.label.title, ModuleDeclarationLimits.MAX_TITLE_CODE_POINTS) }
