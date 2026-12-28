package app.receptor.broker.ui.screens.agent

import app.receptor.uikit.R as KitR
import app.receptor.uikit.control.ButtonStack
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.sheet.Sheet
import app.receptor.uikit.sheet.SheetTapGuard
import app.receptor.uikit.sheet.SheetTitle
import app.receptor.uikit.sheet.SheetWarning
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.broker.ui.*
import receptor.core.net.SiteListEntry
import receptor.core.net.SitePattern
import receptor.core.net.StarterSite
import receptor.core.net.StarterSiteState
import receptor.core.policy.InternetAccess

internal data class StarterSiteRow(val site: StarterSite, val state: StarterSiteState, val isOn: Boolean) {
    val canToggle: Boolean
        get() = state == StarterSiteState.AVAILABLE
}

internal data class StarterSitesToAllow(val sites: List<StarterSite>, val patterns: List<SitePattern>) {
    val siteCount: Int
        get() = sites.size
}

internal object StarterSitesSelection {
    fun listRows(selected: Set<StarterSite>, allowed: List<SitePattern>, blocked: List<SitePattern>): List<StarterSiteRow> =
        StarterSite.entries.map { site ->
            val state = site.toState(allowed, blocked)
            val isOn = when (state) {
                StarterSiteState.AVAILABLE -> site in selected
                StarterSiteState.ALLOWED -> true
                StarterSiteState.BLOCKED -> false
            }
            StarterSiteRow(site, state, isOn)
        }

    fun toggle(selected: Set<StarterSite>, site: StarterSite, isOn: Boolean): Set<StarterSite> =
        if (isOn) selected + site else selected - site

    fun toSitesToAllow(selected: Set<StarterSite>, allowed: List<SitePattern>, blocked: List<SitePattern>): StarterSitesToAllow {
        val sites = listRows(selected, allowed, blocked).filter { it.canToggle && it.isOn }.map { it.site }
        val patterns = sites.flatMap { it.patterns }.filterNot { SiteListEntry.isAlreadyAllowed(allowed, blocked, it) }
        return StarterSitesToAllow(sites, patterns)
    }
}

@StringRes
internal fun toStarterSiteLabel(site: StarterSite): Int = when (site) {
    StarterSite.WIKIPEDIA -> R.string.sites_suggested_wikipedia
    StarterSite.WEATHER_FORECASTS -> R.string.sites_suggested_weather
    StarterSite.GITHUB_API -> R.string.sites_suggested_github_api
    StarterSite.PYTHON_PACKAGES -> R.string.sites_suggested_python
    StarterSite.NPM_PACKAGES -> R.string.sites_suggested_npm
}

internal fun toStarterSiteSubtitle(row: StarterSiteRow, getText: (Int, List<Any>) -> String): String {
    val hosts = row.site.patterns.joinToString(", ") { it.canonical }
    val stateLabel = when (row.state) {
        StarterSiteState.AVAILABLE -> return hosts
        StarterSiteState.ALLOWED -> R.string.abilities_allowed
        StarterSiteState.BLOCKED -> R.string.sites_blocked
    }
    return getText(R.string.common_agent_line, listOf(hosts, getText(stateLabel, emptyList())))
}

internal fun toAllowSitesButtonLabel(
    count: Int,
    getNone: () -> String,
    getCounted: (Int) -> String,
): String = if (count == 0) getNone() else getCounted(count)

@Composable
internal fun allowSitesButtonLabel(count: Int): String {
    val context = LocalContext.current
    return toAllowSitesButtonLabel(
        count = count,
        getNone = { context.getString(R.string.sites_allow_count_none) },
        getCounted = { context.resources.getCountedString(R.string.sites_allow_count_one, R.string.sites_allow_count_other, it, it) },
    )
}

@Composable
internal fun StarterSitesList(
    allowed: List<SitePattern>,
    blocked: List<SitePattern>,
    selected: Set<StarterSite>,
    onSelectedChange: (Set<StarterSite>) -> Unit,
) {
    val context = LocalContext.current
    Group {
        StarterSitesSelection.listRows(selected, allowed, blocked).forEach { row ->
            item {
                ListRow(
                    title = stringResource(toStarterSiteLabel(row.site)),
                    subtitle = toStarterSiteSubtitle(row, context::getStringWithArgs),
                    trailing = Trailing.Switch(checked = row.isOn, enabled = row.canToggle) { on ->
                        onSelectedChange(StarterSitesSelection.toggle(selected, row.site, on))
                    },
                )
            }
        }
    }
    Gap(Dimens.itemGap)
    SheetWarning(stringResource(R.string.sites_send_warning))
}

@Composable
internal fun StarterSitesSheet(
    allowed: List<SitePattern>,
    blocked: List<SitePattern>,
    asker: PermissionAsker,
    onDismiss: () -> Unit,
) {
    var selectedList by rememberSaveable { mutableStateOf(arrayListOf<StarterSite>()) }
    val selected = selectedList.toSet()
    val toAllow = StarterSitesSelection.toSitesToAllow(selected, allowed, blocked)
    val guard = remember { SheetTapGuard() }

    Sheet(onDismiss) {
        SheetTitle(stringResource(R.string.sites_suggested))
        Gap(Dimens.inset)
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            StarterSitesList(
                allowed = allowed,
                blocked = blocked,
                selected = selected,
                onSelectedChange = { next -> selectedList = ArrayList(next) },
            )
        }
        Gap(Dimens.section)
        ButtonStack {
            FilledButton(
                allowSitesButtonLabel(toAllow.siteCount),
                { guard.confirm(onDismiss) { asker.askAllowSites(toAllow) } },
                Modifier.fillMaxWidth(),
                enabled = toAllow.siteCount > 0,
                icon = Glyphs.fingerprint,
            )
            OutlinedButton(stringResource(KitR.string.common_cancel), { guard.cancel(onDismiss) }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun StarterSitesOffer(
    internet: InternetAccess,
    allowed: List<SitePattern>,
    blocked: List<SitePattern>,
    asker: PermissionAsker,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    if (StarterSite.shouldOffer(internet, allowed, blocked)) {
        QuietButton(
            stringResource(R.string.sites_suggested),
            { choosing = true },
            Modifier.padding(horizontal = Dimens.unit),
            contentPadding = PaddingValues(vertical = Dimens.itemGap),
        )
    }
    if (choosing) {
        StarterSitesSheet(
            allowed = allowed,
            blocked = blocked,
            asker = asker,
            onDismiss = { choosing = false },
        )
    }
}
