package app.receptor.broker.ui.screens.agent

import app.receptor.uikit.page.ListRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.*

@Composable
internal fun PeopleLimit(app: BrokerApp, nav: Nav, tick: Long, forMessages: Boolean = false) {
    val count = remember(tick) { app.allowList.all().size }
    val line = if (forMessages) {
        countedStringResource(R.string.abilities_people_scope_one, R.string.abilities_people_scope_other, count, count)
    } else {
        countedStringResource(R.string.abilities_people_count_one, R.string.abilities_people_count_other, count, count)
    }
    ListRow(
        stringResource(R.string.abilities_people),
        subtitle = line,
        singleLineSubtitle = true,
        onClick = { nav.push(Route.People) },
    )
}

@Composable
internal fun AppsLimit(app: BrokerApp, nav: Nav, tick: Long, resumed: Int) {
    val (allowed, hidden) = remember(tick, resumed) {
        val hidden = app.denyList.listHiddenPackages().filter { isInstalled(app, it) }.toSet()
        val allowed = app.prefs.apps().count { (pkg, rule) -> rule.allowed && pkg !in hidden && isInstalled(app, pkg) }
        allowed to hidden.size
    }
    ListRow(
        stringResource(R.string.abilities_apps),
        subtitle = stringResource(R.string.abilities_apps_counts, allowed, hidden),
        onClick = { nav.push(Route.HiddenApps) },
    )
}

@Composable
internal fun SitesLimit(app: BrokerApp, nav: Nav, tick: Long) {
    val allowed = remember(tick) { app.prefs.allowedSites().size }
    val blocked = remember(tick) { app.prefs.blockedSites().size }
    val allowedText = when (allowed) {
        0 -> stringResource(R.string.abilities_sites_none)
        else -> countedStringResource(R.string.abilities_sites_one, R.string.abilities_sites_other, allowed, allowed)
    }
    val subtitle = if (blocked > 0) stringResource(R.string.abilities_sites_with_blocked, allowedText, blocked) else allowedText
    ListRow(
        stringResource(R.string.abilities_sites),
        subtitle = subtitle,
        singleLineSubtitle = true,
        onClick = { nav.push(Route.AllowedSites) },
    )
}
