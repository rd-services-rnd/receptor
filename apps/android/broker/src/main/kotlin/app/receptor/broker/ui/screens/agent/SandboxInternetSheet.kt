package app.receptor.broker.ui.screens.agent

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.broker.ui.AnySiteInternetDetails
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.page.Gap
import app.receptor.broker.ui.PermissionAsker
import app.receptor.uikit.page.RadioGroup
import app.receptor.uikit.page.RadioRow
import app.receptor.uikit.sheet.ConfirmSheet
import app.receptor.uikit.sheet.SheetAction
import app.receptor.broker.ui.countedStringResource
import app.receptor.broker.ui.toInternetLabel
import receptor.core.net.SitePattern
import receptor.core.policy.InternetAccess
import receptor.core.sandbox.SandboxUsage

@Composable
internal fun SandboxInternetSheet(
    agentName: String,
    current: InternetAccess,
    isCustomMode: Boolean,
    usage: SandboxUsage?,
    allowed: List<SitePattern>,
    blocked: List<SitePattern>,
    asker: PermissionAsker,
    onDismiss: () -> Unit,
    onEditSites: () -> Unit,
    onSave: (InternetAccess) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf(current) }
    val widens = !selected.isNarrowerOrEqual(current)
    val showsWarning = showsAnySiteWarning(current, selected)
    val allowedCount = allowed.size
    val allowedSubtitle = when (allowedCount) {
        0 -> stringResource(R.string.sandbox_internet_allowed_empty)
        else -> countedStringResource(R.string.sandbox_internet_allowed_one, R.string.sandbox_internet_allowed_other, allowedCount, allowedCount)
    }
    ConfirmSheet(
        stringResource(R.string.sandbox_internet_sheet_title, agentName),
        SheetAction(
            stringResource(toInternetSaveText(current, selected)),
            if (widens) SheetAction.Kind.FINGERPRINT else SheetAction.Kind.PLAIN,
            dismissOnClick = true,
            isEnabled = selected != current,
        ) { onSave(selected) },
        onDismiss = onDismiss,
    ) {
        Gap(Dimens.inset)
        RadioGroup {
            item {
                RadioRow(stringResource(toInternetLabel(InternetAccess.OFF)), selected == InternetAccess.OFF, onSelect = { selected = InternetAccess.OFF },
                    subtitle = stringResource(R.string.sandbox_internet_off_line))
            }
            item {
                RadioRow(stringResource(toInternetLabel(InternetAccess.ALLOWED_SITES)), selected == InternetAccess.ALLOWED_SITES, onSelect = { selected = InternetAccess.ALLOWED_SITES },
                    subtitle = allowedSubtitle)
            }
            item {
                RadioRow(
                    stringResource(toInternetLabel(InternetAccess.ANY_SITE)),
                    selected == InternetAccess.ANY_SITE,
                    onSelect = { selected = InternetAccess.ANY_SITE },
                    subtitle = if (showsWarning) null else stringResource(R.string.sandbox_internet_any_line),
                )
            }
        }
        if (showsWarning) AnySiteInternetDetails(usage, showsModeChange = !isCustomMode)
        if (selected == InternetAccess.ALLOWED_SITES) {
            QuietButton(
                stringResource(R.string.sandbox_internet_edit_sites),
                onEditSites,
                Modifier.padding(horizontal = Dimens.unit),
                contentPadding = PaddingValues(vertical = Dimens.itemGap),
            )
        }
        StarterSitesOffer(selected, allowed, blocked, asker)
    }
}

internal fun showsAnySiteWarning(current: InternetAccess, selected: InternetAccess): Boolean =
    selected == InternetAccess.ANY_SITE && current != InternetAccess.ANY_SITE

@StringRes
internal fun toInternetSaveText(current: InternetAccess, selected: InternetAccess): Int =
    if (showsAnySiteWarning(current, selected)) R.string.sandbox_internet_turn_on else R.string.sandbox_internet_save

internal fun needsInternetSecondSheet(current: InternetAccess, selected: InternetAccess): Boolean =
    !showsAnySiteWarning(current, selected)
