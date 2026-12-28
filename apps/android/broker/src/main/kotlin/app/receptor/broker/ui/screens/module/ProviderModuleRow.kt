package app.receptor.broker.ui.screens.module

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.modules.ModuleCandidate
import app.receptor.broker.ui.AppIcon
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.theme.Dimens
import receptor.core.abilities.AbilityId
import receptor.core.modules.ModuleInterface.Standard

internal fun findAbilityProvider(app: BrokerApp, id: AbilityId): ModuleCandidate? =
    Standard.entries.firstOrNull { it.findSharedAbility() == id }?.let { app.modules.findProvider(it.version) }

@Composable
internal fun ProviderModuleRow(module: ModuleCandidate, onOpen: () -> Unit) = ListRow(
    module.pkg.label, subtitle = stringResource(R.string.modules_settings_and_app), leading = { AppIcon(module.packageName, Dimens.icon) }, onClick = onOpen,
)
