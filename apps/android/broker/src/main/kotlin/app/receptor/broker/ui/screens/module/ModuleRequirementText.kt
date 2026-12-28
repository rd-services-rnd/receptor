package app.receptor.broker.ui.screens.module

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.broker.modules.InstalledModule
import app.receptor.broker.modules.ModuleCandidate
import app.receptor.broker.ui.AppIcon
import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import receptor.core.modules.ModuleInterface
import receptor.core.modules.ModuleTurnOnRefusal

internal sealed interface ModuleNeed {
    data class Ready(val module: InstalledModule) : ModuleNeed
    data class TurnOnFirst(val module: InstalledModule) : ModuleNeed
    data class NotInstalled(val key: ModuleInterface) : ModuleNeed

    companion object {
        fun find(key: ModuleInterface, installed: List<InstalledModule>): ModuleNeed =
            installed.firstOrNull { key in it.serving }?.let(::Ready)
                ?: installed.firstOrNull { key in it.candidate.parsed?.interfaces.orEmpty() }?.let(::TurnOnFirst)
                ?: NotInstalled(key)
    }
}

@StringRes
internal fun ModuleTurnOnRefusal.toTextRes(): Int? = when (this) {
    is ModuleTurnOnRefusal.MissingProvider -> null
    ModuleTurnOnRefusal.Loop -> R.string.modules_need_each_other
    ModuleTurnOnRefusal.ChainTooLong -> R.string.modules_chain_too_long
}

@Composable
internal fun toRequirementName(key: ModuleInterface): String =
    ModuleInterface.findStandard(key)?.let { stringResource(it.toOwnerNameRes()) } ?: key.key

@Composable
internal fun ModuleNeeds(candidate: ModuleCandidate, installed: List<InstalledModule>, openModule: (String) -> Unit) {
    val requires = candidate.parsed?.requires.orEmpty().sortedBy { it.key }
    if (requires.isEmpty()) return
    SectionLabel(stringResource(R.string.modules_needs))
    Group {
        requires.forEach { key -> item { ModuleNeedRow(ModuleNeed.find(key, installed), openModule) } }
    }
}

@Composable
private fun ModuleNeedRow(need: ModuleNeed, openModule: (String) -> Unit) = when (need) {
    is ModuleNeed.Ready -> NeededModule(need.module, isReady = true, openModule)
    is ModuleNeed.TurnOnFirst -> NeededModule(need.module, isReady = false, openModule)
    is ModuleNeed.NotInstalled -> ListRow(
        toRequirementName(need.key).replaceFirstChar(Char::uppercase),
        subtitle = stringResource(R.string.modules_needs_provider), subtitleTint = ReceptorTheme.colors.ask,
    )
}

@Composable
private fun NeededModule(module: InstalledModule, isReady: Boolean, openModule: (String) -> Unit) {
    val packageName = module.candidate.packageName
    ListRow(
        module.candidate.pkg.label,
        leading = { AppIcon(packageName, Dimens.icon) },
        value = if (isReady) stringResource(R.string.common_on) else null,
        subtitle = if (isReady) null else stringResource(R.string.modules_turn_on_first),
        subtitleTint = ReceptorTheme.colors.ask,
        onClick = { openModule(packageName) },
    )
}

@Composable
internal fun ModuleTurnOnRefusalBanners(refusal: ModuleTurnOnRefusal) {
    val text = refusal.toTextRes() ?: return
    Banner(stringResource(text), Modifier.padding(top = Dimens.inset))
}

internal fun findHandlerLabel(key: ModuleInterface, installed: List<InstalledModule>): String? =
    installed.firstOrNull { key in it.serving }?.candidate?.pkg?.label
