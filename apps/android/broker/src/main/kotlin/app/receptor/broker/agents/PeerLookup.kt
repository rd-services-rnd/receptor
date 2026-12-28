package app.receptor.broker.agents

import android.content.Context
import android.content.pm.PackageManager
import app.receptor.androidkit.ReceptorPeerLookup
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.Peer
import receptor.core.wire.PeerApp

class PeerLookup(private val context: Context) {
    private val peers = ReceptorPeerLookup(context)

    fun find(uid: Int): Peer? = peers.find(uid)

    fun listInstalledSandboxes(): Map<SandboxSlot, Int> = listInstalledSandboxUids().filter { (slot, uid) -> isSandboxPeer(slot, uid) }

    internal fun listInstalledSandboxUids(): Map<SandboxSlot, Int> = SandboxSlot.entries.mapNotNull { slot ->
        findUidOrNullWhenNotInstalled(slot.packageName)?.let { slot to it }
    }.toMap()

    internal fun isSandboxPeer(slot: SandboxSlot, uid: Int): Boolean = find(uid)?.app == PeerApp.Sandbox(slot)

    private fun findUidOrNullWhenNotInstalled(packageName: String): Int? = try {
        context.packageManager.getPackageUid(packageName, 0)
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }
}
