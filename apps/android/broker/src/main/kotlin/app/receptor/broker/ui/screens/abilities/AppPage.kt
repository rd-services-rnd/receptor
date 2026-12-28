package app.receptor.broker.ui.screens.abilities

import android.content.res.Resources
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.apps.AppAccess
import app.receptor.broker.apps.AppStanding
import app.receptor.broker.apps.hasRestrictions
import app.receptor.broker.apps.toText
import app.receptor.broker.storage.Prefs
import app.receptor.broker.ui.*
import app.receptor.broker.ui.screens.hideFromAgents
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.fingerprint.Fingerprint
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import receptor.core.apps.AppLabels.Fallback
import receptor.core.audit.AppRemoval
import receptor.core.audit.AuditAction

@Composable
internal fun AppPage(app: BrokerApp, nav: Nav, packageName: String, tick: Long) {
    val resources = LocalContext.current.resources
    val fingerprint = rememberFingerprint()
    val resumed = rememberResumeCount()
    val label = remember(packageName, resumed) { app.labels.readOrUsePackageName(packageName, Fallback.MISSING_PACKAGE) }
    val rule = remember(tick, packageName) { app.prefs.apps()[packageName] }
    val standing = remember(tick, packageName) { AppStanding.find(rule, isHidden = packageName in app.denyList.listHandHidden()) }
    val hasPin = packageName in rememberSavedPins(app, tick, resumed)?.listAppPackages().orEmpty()
    val changes = AppChanges(app, packageName, label, fingerprint, resources)

    Page(label, nav, buttons = findMainAction(standing, label, changes)) {
        Gap(Dimens.labelGap)
        Group {
            item {
                ListRow(
                    stringResource(standing.title),
                    subtitle = if (hasPin) stringResource(R.string.abilities_pin_saved) else null,
                    leading = { AppIcon(packageName) },
                    value = rule?.takeIf { standing == AppStanding.ALLOWED }?.let { toLastUsedText(it.lastUsed) },
                )
            }
        }
        if (standing == AppStanding.HIDDEN) return@Page
        if (rule != null && standing == AppStanding.ALLOWED) {
            Gap(Dimens.section)
            AppAccessRows({ it.isOn(rule) }, changes::askAccess)
        }
        Gap(Dimens.section)
        Group {
            if (rule != null) item {
                val removal = AppRemoval.toAppRemoval(rule.allowed)
                ListRow(stringResource(removal.toText().button, label), onClick = { changes.askRemoval(rule) })
            }
            item { ListRow(stringResource(R.string.abilities_hide_from_agents, label), onClick = { hideFromAgents(app, packageName, label) }) }
        }
    }
}

@Composable
internal fun toLastUsedText(lastUsedMs: Long): String =
    if (lastUsedMs > 0) stringResource(R.string.abilities_used_on, dayWord(lastUsedMs, LocalContext.current::getStringWithArgs)) else stringResource(R.string.abilities_not_used_yet)

private fun findMainAction(standing: AppStanding, label: String, changes: AppChanges): (@Composable ColumnScope.() -> Unit)? =
    when (standing) {
        AppStanding.ALLOWED -> null
        AppStanding.HIDDEN -> ({ FingerprintButton(stringResource(R.string.abilities_show_to_agents, label), changes::askShow) })
        AppStanding.DECLINED, AppStanding.ASKS -> ({ FingerprintButton(stringResource(R.string.abilities_allow_app, label), changes::askAllow) })
    }

@Composable
private fun FingerprintButton(text: String, onClick: () -> Unit) =
    FilledButton(text, onClick, Modifier.fillMaxWidth(), icon = Glyphs.fingerprint)

private class AppChanges(
    private val app: BrokerApp,
    private val packageName: String,
    private val label: String,
    private val fingerprint: Fingerprint,
    private val resources: Resources,
) {
    fun askShow() = fingerprint.ask(resources.getString(R.string.abilities_show_to_agents_ask, label)) {
        app.denyList.show(packageName)
        app.ownerDid(AuditAction.DENYLIST_REMOVE, label)
    }

    fun askAllow() = fingerprint.ask(resources.getString(R.string.abilities_allow_ask, label)) {
        val lastUsed = app.prefs.apps()[packageName]?.lastUsed ?: 0
        app.prefs.setApp(packageName, Prefs.AppRule.buildAllowedByOwner(System.currentTimeMillis(), lastUsed))
        app.ownerDid(AuditAction.APP_ALLOW, label, "approved")
    }

    fun askRemoval(rule: Prefs.AppRule) {
        if (rule.hasRestrictions) fingerprint.ask(resources.getString(R.string.app_access_reset, label)) { remove(rule) }
        else remove(rule)
    }

    fun askAccess(access: AppAccess, isOn: Boolean) {
        val title = resources.getString(access.title)
        if (isOn) fingerprint.ask(resources.getString(R.string.app_access_enable, title, label)) { saveAccess(access, title, isOn) }
        else saveAccess(access, title, isOn)
    }

    private fun remove(rule: Prefs.AppRule) {
        app.prefs.setApp(packageName, null)
        app.ownerDid(AuditAction.APP_REMOVE, label, AppRemoval.toAppRemoval(rule.allowed).outcome)
    }

    private fun saveAccess(access: AppAccess, title: String, isOn: Boolean) = app.auditedWrites.transaction {
        val current = app.prefs.apps()[packageName]?.takeIf { it.allowed } ?: return@transaction
        if (access.isOn(current) == isOn) return@transaction
        app.prefs.setApp(packageName, access.update(current, isOn))
        val line = if (isOn) R.string.app_access_on else R.string.app_access_off
        app.ownerDid(AuditAction.APP_ACCESS, resources.getString(line, title, label))
    }
}
