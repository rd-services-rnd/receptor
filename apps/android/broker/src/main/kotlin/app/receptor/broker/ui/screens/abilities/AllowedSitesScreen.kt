package app.receptor.broker.ui.screens.abilities

import app.receptor.uikit.control.TextLine
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.sheet.ConfirmDialog
import app.receptor.uikit.sheet.ConfirmSheet
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.sheet.SheetLead
import app.receptor.uikit.sheet.SheetWarning
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import androidx.annotation.StringRes
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.R
import app.receptor.broker.risk.SiteRules
import app.receptor.broker.ui.*
import receptor.core.net.SiteListEntry
import receptor.core.net.SitePattern
import receptor.core.net.SitePatternError
import receptor.core.net.SitePatternResult
import receptor.core.net.StarterSite
import receptor.core.policy.ModeText
import app.receptor.broker.ui.screens.agent.StarterSitesSheet

@Composable
internal fun AllowedSitesScreen(app: BrokerApp, nav: Nav, tick: Long) {
    val asker = rememberPermissionAsker(app)
    val allowed = remember(tick) { app.prefs.allowedSites() }
    val blocked = remember(tick) { app.prefs.blockedSites() }
    val codeAgents = remember(tick) { OwnerPermissions.listAgents(app).filter { it.record.settings.code.runsCode } }
    var addingAllowed by rememberSaveable { mutableStateOf(false) }
    var choosingStarter by rememberSaveable { mutableStateOf(false) }
    var addingBlocked by rememberSaveable { mutableStateOf(false) }
    var removingAllowedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var removingBlockedKey by rememberSaveable { mutableStateOf<String?>(null) }
    val removingAllowed = removingAllowedKey?.let { key -> allowed.firstOrNull { it.canonical == key } }
    val removingBlocked = removingBlockedKey?.let { key -> blocked.firstOrNull { it.canonical == key } }

    Page(stringResource(R.string.sites_title), nav) {
        Para(stringResource(R.string.sites_scope), quiet = true, top = Dimens.labelGap)
        Gap(Dimens.inset)
        Group {
            item { ListRow(stringResource(R.string.sites_add), icon = Glyphs.plus, onClick = { addingAllowed = true }) }
            if (StarterSite.hasAvailable(allowed, blocked)) {
                item { ListRow(stringResource(R.string.sites_suggested), onClick = { choosingStarter = true }) }
            }
            allowed.forEach { site -> item { SiteRow(site) { removingAllowedKey = site.canonical } } }
        }

        SectionLabel(stringResource(R.string.sites_blocked_heading))
        Group {
            item { ListRow(stringResource(R.string.sites_block_add), icon = Glyphs.plus, onClick = { addingBlocked = true }) }
            blocked.forEach { site -> item { SiteRow(site) { removingBlockedKey = site.canonical } } }
        }
        Para(stringResource(R.string.sites_blocked_intro), quiet = true, top = Dimens.labelGap)

        if (codeAgents.isNotEmpty()) {
            SectionLabel(stringResource(R.string.sites_used_by))
            Group {
                codeAgents.forEach { agent ->
                    item {
                        val mode = ModeText.toTitle(agent.record.view)
                        val internet = stringResource(toInternetLabel(agent.record.settings.internet))
                        ListRow(
                            agent.connection.name,
                            subtitle = stringResource(R.string.common_agent_line, mode, internet),
                            onClick = { nav.pushOrReturnTo(Route.Connection(agent.connection.id)) },
                        )
                    }
                }
            }
        }
    }

    if (addingAllowed) {
        AddSiteSheet(
            title = stringResource(R.string.sites_add),
            actionLabel = stringResource(R.string.sites_add_action),
            needsFingerprint = true,
            duplicateText = R.string.sites_error_already_allowed,
            isDuplicate = { SiteListEntry.isAlreadyAllowed(allowed, blocked, it) },
            onDismiss = { addingAllowed = false },
            onSubmit = { pattern ->
                addingAllowed = false
                asker.askAllowSite(pattern)
            },
        )
    }

    if (choosingStarter) {
        StarterSitesSheet(
            allowed = allowed,
            blocked = blocked,
            asker = asker,
            onDismiss = { choosingStarter = false },
        )
    }

    if (addingBlocked) {
        AddSiteSheet(
            title = stringResource(R.string.sites_block_add),
            actionLabel = stringResource(R.string.sites_block_action),
            needsFingerprint = false,
            duplicateText = R.string.sites_error_already_blocked,
            isDuplicate = { SiteListEntry.isAlreadyBlocked(allowed, blocked, it) },
            onDismiss = { addingBlocked = false },
            onSubmit = { pattern ->
                addingBlocked = false
                asker.blockSite(pattern)
            },
        )
    }

    removingAllowed?.let { site ->
        ConfirmDialog(
            stringResource(R.string.sites_remove_title, site.canonical),
            stringResource(toRemoveAllowedLine(allowed, site)),
            SheetAction(stringResource(R.string.sites_remove_action), SheetAction.Kind.DESTRUCTIVE) { asker.removeAllowedSite(site) },
            onDismiss = { removingAllowedKey = null },
        )
    }

    removingBlocked?.let { site ->
        ConfirmSheet(
            stringResource(R.string.sites_unblock_title, site.canonical),
            SheetAction(stringResource(R.string.sites_remove_action), toUnblockKind(allowed, site)) { asker.askRemoveBlockedSite(site) },
            onDismiss = { removingBlockedKey = null },
        ) { SheetLead(stringResource(toUnblockLine(allowed, site))) }
    }
}

@Composable
internal fun AddSiteSheet(
    title: String,
    actionLabel: String,
    needsFingerprint: Boolean,
    @StringRes duplicateText: Int,
    isDuplicate: (SitePattern) -> Boolean,
    onDismiss: () -> Unit,
    onSubmit: (SitePattern) -> Unit,
) {
    val c = ReceptorTheme.colors
    var input by rememberSaveable { mutableStateOf("") }
    val parsed = remember(input) { SitePattern.parse(input) }
    val valid = (parsed as? SitePatternResult.Valid)?.pattern
    val isDuplicateEntry = valid != null && isDuplicate(valid)
    val errorText = (parsed as? SitePatternResult.Invalid)?.takeIf { input.isNotBlank() }?.let { siteErrorText(it) }
        ?: stringResource(duplicateText).takeIf { isDuplicateEntry }

    ConfirmSheet(
        title,
        SheetAction(
            actionLabel,
            if (needsFingerprint) SheetAction.Kind.FINGERPRINT else SheetAction.Kind.PLAIN,
            dismissOnClick = true,
            isEnabled = valid != null && !isDuplicateEntry,
        ) { valid?.let(onSubmit) },
        onDismiss = onDismiss,
    ) {
        Gap(Dimens.itemGap)
        TextLine(input, { input = it }, stringResource(R.string.sites_field_label), mono = true)
        errorText?.let {
            Gap(Dimens.unit)
            Text(it, style = ReceptorTheme.type.small, color = c.danger)
        }
        if (valid != null && needsFingerprint && valid.isSharedHostingWildcard) {
            Gap(Dimens.itemGap)
            SheetWarning(stringResource(R.string.sites_shared_host_warning, valid.host))
        }
        Gap(Dimens.itemGap)
        Text(stringResource(R.string.sites_examples_heading), style = ReceptorTheme.type.smallMedium, color = c.text2)
        Gap(Dimens.unit)
        Text(stringResource(R.string.sites_examples_body), style = ReceptorTheme.type.small, color = c.text2)
        Gap(Dimens.unit)
        Text(stringResource(R.string.sites_default_ports), style = ReceptorTheme.type.small, color = c.text2)
        if (needsFingerprint) {
            Gap(Dimens.itemGap)
            SheetWarning(stringResource(R.string.sites_send_warning))
        }
    }
}

@Composable
private fun SiteRow(site: SitePattern, onRemove: () -> Unit) =
    ListRow(site.canonical, subtitle = siteSubtitle(site), trailing = Trailing.Pill(stringResource(R.string.sites_remove_action), onClick = onRemove))

@StringRes
internal fun toRemoveAllowedLine(allowed: List<SitePattern>, site: SitePattern): Int =
    if (allowed.any { it != site && it.overlaps(site) }) R.string.sites_remove_still_covered else R.string.sites_asks_first

@StringRes
internal fun toUnblockLine(allowed: List<SitePattern>, site: SitePattern): Int =
    if (SiteRules.needsFingerprintToUnblock(allowed, site)) R.string.sites_unblock_no_asking else R.string.sites_asks_first

internal fun toUnblockKind(allowed: List<SitePattern>, site: SitePattern): SheetAction.Kind =
    if (SiteRules.needsFingerprintToUnblock(allowed, site)) SheetAction.Kind.FINGERPRINT else SheetAction.Kind.PLAIN

@Composable
private fun siteSubtitle(site: SitePattern): String {
    val port = site.port
    return when {
        site.isWildcard && port != null -> stringResource(R.string.common_agent_line, stringResource(R.string.sites_any_under, site.host), stringResource(R.string.sites_port_only, port))
        site.isWildcard -> stringResource(R.string.sites_any_under, site.host)
        port != null -> stringResource(R.string.sites_port_only, port)
        else -> stringResource(R.string.sites_only_this)
    }
}

@Composable
private fun siteErrorText(invalid: SitePatternResult.Invalid): String = when (invalid.error) {
    SitePatternError.EMPTY -> ""
    SitePatternError.HAS_SCHEME -> stringResource(R.string.sites_error_scheme, invalid.badPart.orEmpty())
    SitePatternError.HAS_PATH_OR_QUERY -> stringResource(R.string.sites_error_path, invalid.badPart.orEmpty())
    SitePatternError.BARE_WILDCARD -> stringResource(R.string.sites_error_bare_wildcard)
    SitePatternError.INVALID_WILDCARD -> stringResource(R.string.sites_error_wildcard)
    SitePatternError.WILDCARD_ON_IP -> stringResource(R.string.sites_error_wildcard_ip)
    SitePatternError.WILDCARD_SINGLE_LABEL -> stringResource(R.string.sites_error_wildcard_tld)
    SitePatternError.INVALID_PORT -> stringResource(R.string.sites_error_port)
    SitePatternError.INVALID_HOST -> stringResource(R.string.sites_error_host)
}
