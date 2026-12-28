package app.receptor.broker.ui.screens.module

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.AppIcon
import app.receptor.broker.ui.openAppInfo
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import receptor.core.auth.Connection
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot

internal fun listAssignedNames(
    connections: List<Connection>,
    findAssignment: (String) -> SandboxAssignment?,
    isInstalledPeer: (SandboxSlot, Int) -> Boolean,
): Map<String, String> = buildMap {
    for (connection in connections) {
        val assignment = findAssignment(connection.id) ?: continue
        if (isInstalledPeer(assignment.slot, assignment.uid)) put(assignment.slot.packageName, connection.name)
    }
}

internal enum class SandboxPackage(val canOpen: Boolean) {
    WRONG_KEY(canOpen = false),
    INSTALLED(canOpen = true),
}

internal fun listSandboxPackages(
    installed: Map<SandboxSlot, Int>,
    isInstalledPeer: (SandboxSlot, Int) -> Boolean,
): Map<SandboxSlot, SandboxPackage> = SandboxSlot.entries.mapNotNull { slot ->
    installed[slot]?.let { uid -> slot to if (isInstalledPeer(slot, uid)) SandboxPackage.INSTALLED else SandboxPackage.WRONG_KEY }
}.toMap()

@Composable
internal fun InstalledSandboxes(app: BrokerApp, tick: Long) {
    val resumed = rememberResumeCount()
    val packages = remember(tick, resumed) { listSandboxPackages(app.peers.listInstalledSandboxUids(), app.peers::isSandboxPeer) }
    val names = remember(app, tick) { listAssignedNames(app.auth.connections(), app.sandboxStore::find, app.peers::isSandboxPeer) }
    val context = LocalContext.current
    SandboxPackageRows(packages, names) { slot ->
        if (slot in app.peers.listInstalledSandboxes()) openAppInfo(context, slot.packageName)
    }
}

@Composable
internal fun SandboxPackageRows(packages: Map<SandboxSlot, SandboxPackage>, names: Map<String, String>, onOpen: (SandboxSlot) -> Unit) {
    if (packages.isEmpty()) return
    val resources = LocalContext.current.resources
    SectionLabel(stringResource(R.string.sandbox_packages))
    Group {
        packages.forEach { (slot, state) ->
            item {
                val owner = names[slot.packageName]?.takeIf { state.canOpen }
                ListRow(
                    title = resources.getSandboxName(slot),
                    value = when {
                        owner != null -> owner
                        state.canOpen -> stringResource(R.string.sandbox_free)
                        else -> null
                    },
                    subtitle = if (state.canOpen) null else stringResource(R.string.sandbox_wrong_key),
                    leading = if (state.canOpen) ({ AppIcon(slot.packageName, Dimens.icon) }) else null,
                    onClick = if (state.canOpen) ({ onOpen(slot) }) else null,
                )
            }
        }
    }
}

private fun Resources.getSandboxName(slot: SandboxSlot): String =
    getString(if (slot.hasInternet) R.string.sandbox_online_number else R.string.sandbox_offline_number, slot.key.takeLast(1))
