package app.receptor.broker.phone

import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.remote.Links
import receptor.core.activity.ActivityItem
import receptor.core.activity.ActivitySubject
import receptor.core.files.DeviceTransfer
import receptor.core.gateway.DeviceSet
import receptor.server.hosted.DeviceTransferClient
import java.io.IOException
import receptor.core.files.AppFolders
import receptor.core.files.AppStorage
import receptor.core.files.FileLinkAddress
import receptor.core.files.FrontHome
import receptor.core.files.PathKind
import receptor.core.wire.FileReply
import receptor.core.sandbox.SandboxAssignment
import receptor.core.files.LinkKind
import receptor.core.cli.requireShareablePath
import receptor.core.cli.Reason
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Exit
import receptor.core.cli.ArgumentParser
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandFailure
import receptor.core.cli.FileLinkInput
import receptor.core.cli.FileLinkTier
import receptor.core.cli.NotFoundText
import receptor.core.cli.Opt
import receptor.core.cli.Reasons
import receptor.core.cli.Tier
import java.io.File
import java.time.Instant

internal fun getFileLinkAddress(app: BrokerApp): FileLinkAddress =
    app.shell.findFileLinkAddress() ?: throw receptor.core.cli.Reasons.fail(Reason.UNAVAILABLE, receptor.core.cli.UnavailableCause.NO_LINK_ADDRESS.message,
        "${app.prefs.ownerName} can set one up in Receptor, under Connections, How they reach it.")

internal fun findOwnSandbox(app: BrokerApp, call: Call): SandboxAssignment? = findOwnSandbox(app, call.caller.connectionId)

internal fun findOwnSandbox(app: BrokerApp, connectionId: String): SandboxAssignment? {
    val code = OwnerPermissions.findAgent(app, connectionId)?.settings?.code ?: return null
    return app.sandboxStore.find(connectionId)?.takeIf { SandboxAssignment.fits(it.slot, code) }
}

private fun isInsideFrontLinkRoots(folders: AppFolders, path: String, call: Call): Boolean =
    folders.isInsideFrontHome(path, FrontHome.parse(call.caller.connectionId)) || AppStorage.isInsideSharedStorage(path)

class FilesShare(
    private val folders: AppFolders,
    private val findOwnSandbox: (Call) -> SandboxAssignment?,
    private val getAddress: () -> FileLinkAddress,
    private val createLink: (path: String, sandboxAssignment: String?, ttlMs: Long, isOnce: Boolean, connectionId: String, contentStamp: String?, device: String?) -> Links.Link,
    private val requireContentStamp: suspend (path: String, sandbox: FileReply.Sandbox?) -> String? = { _, _ -> null },
    private val proof: (String) -> DeviceTransfer.Proof? = { null },
    private val bind: suspend (String, String, DeviceSet.Handle, DeviceTransfer.Proof) -> DeviceTransfer.Link = DeviceTransferClient::bind,
    private val revoke: (String, String) -> Unit = { _, _ -> },
) : Command() {
    constructor(app: BrokerApp) : this(
        app.appFolders,
        { findOwnSandbox(app, it) },
        { getFileLinkAddress(app) },
        { path, sandboxAssignment, ttlMs, isOnce, connectionId, contentStamp, device ->
            app.links.create(LinkKind.Known.SHARE, path, sandboxAssignment, ttlMs, isOnce, 0, connectionId, contentStamp, device)
        },
        requireContentStamp = SharedContents(app)::requireStamp,
        proof = { app.sessions.of(it).transferProof },
        revoke = { id, token -> app.links.revoke(id, token) },
    )

    override val arguments = ArgumentParser(FileLinkInput::parseShare)
    override val name = "files share"
    override val usage = "<path>"
    override val summary = "Make an expiring download link for a file or folder (folders come as zip)"
    override val tier = Tier.READ
    override val options = listOf(
        Opt("ttl", "DURATION", "how long the link works (default 1h, at most 7d)"),
        Opt("device", "NAME", "only this device can fetch the file"),
        Opt("once", null, "the link works for one download"),
    )
    override val details = "Sharing without --device from this agent's own online sandbox uses the read tier. Any other share is a send, so it follows this agent's mode and may ask the owner first. Zip sandbox folders before sharing them. The link stops working when the file or folder changes, so share it again after an edit."
    override val asks = true

    override fun outbound(call: Call) = receptor.core.cli.Outbound.SHARES

    override fun describe(call: Call) = call.arguments(arguments).description

    override fun tierFor(call: Call): Tier {
        val ownSandbox = findOwnSandbox(call)
        if (call.arguments(arguments).device.getOrNull() != null) return Tier.OUTBOUND
        return FileLinkTier.forShare(folders, call.arguments(arguments).path.getOrThrow().value, call.caller.connectionId, ownSandbox?.slot)
    }

    override suspend fun check(call: Call) {
        val input = call.arguments(arguments)
        if (input.device.getOrThrow() != null && (getAddress() !is FileLinkAddress.Gateway || proof(call.caller.connectionId) == null)) {
            throw Reasons.fail(Reason.UNAVAILABLE, "Use this command through the device set.")
        }
        val path = input.path.getOrThrow().value
        val storage = folders.find(path)
        val ownSandbox = findOwnSandbox(call)
        val canShare = when {
            ownSandbox == null -> isInsideFrontLinkRoots(folders, path, call)
            storage == AppStorage.Front -> false
            storage is AppStorage.Sandbox -> storage.slot == ownSandbox.slot
            else -> true
        }
        if (!canShare) throw Reasons.fail(Reason.NOT_FOUND, NotFoundText.buildMissingPath(path))
        if (call.io.requireShareablePath(path) == PathKind.FOLDER) {
            if (storage is AppStorage.Sandbox) throw Reasons.fail(Reason.FAILED, SANDBOX_FOLDER_REFUSED)
            call.extra[ARCHIVE] = ".zip"
        }
        call.extra[CONTENT] = readContentStamp(call, path).orEmpty()
    }

    private fun findSharedSandbox(call: Call, path: String) = findOwnSandbox(call)?.takeIf { folders.isInsideOwnSandbox(path, it.slot) }

    private suspend fun readContentStamp(call: Call, path: String) =
        requireContentStamp(path, findSharedSandbox(call, path)?.let { FileReply.Sandbox(it.slot, it.id) })

    override suspend fun run(call: Call): Int {
        val input = call.arguments(arguments)
        val path = input.path.getOrThrow().value
        val contentStamp = readContentStamp(call, path)
        if (contentStamp.orEmpty() != call.extra[CONTENT]) throw Reasons.fail(Reason.FAILED, CONTENT_CHANGED)
        val ttl = input.ttlMs.getOrThrow()
        val address = getAddress()
        val target = input.device.getOrThrow()
        val link = createLink(path, findSharedSandbox(call, path)?.id, ttl, input.isOnce, call.caller.connectionId, contentStamp, target?.value)
        val name = File(path).name
        val url = if (target == null) address.buildDownloadUrl(link.token, name) else {
            var issued = false
            try {
                val gateway = address as? FileLinkAddress.Gateway ?: throw IOException("Missing gateway")
                val credential = proof(call.caller.connectionId) ?: throw IOException("Missing grant")
                val privateUrl = gateway.buildDownloadUrl(link.token, name + call.extra[ARCHIVE].orEmpty())
                bind(gateway.origin, privateUrl, target, credential).url.also { issued = true }
            } catch (_: IOException) {
                call.recordInputFailure("Device share refused")
                throw Reasons.fail(Reason.UNAVAILABLE, "Couldn't share the file with that device.")
            } finally {
                if (!issued) revoke(call.caller.connectionId, link.token)
            }
        }
        call.activitySubject = ActivitySubject(ActivityItem.File(path, contentStamp), link.id)
        call.emit(buildJsonObject {
            put("url", url)
            target?.let { put("device", it.value) }
            put("path", path)
            put("expires", Instant.ofEpochMilli(link.expires).toString())
            put("once", link.once)
        })
        return Exit.OK
    }

    private companion object {
        const val ARCHIVE = "archive"
        const val CONTENT = "content"
        const val CONTENT_CHANGED = "The file or folder changed before the link was made. Share it again."
        const val SANDBOX_FOLDER_REFUSED = "A folder in a sandbox can't be shared. Zip it, then share the zip file."
    }
}

class FilesReceive(private val app: BrokerApp) : Command() {
    override val arguments = ArgumentParser(FileLinkInput::parseReceive)
    override val name = "files receive"
    override val summary = "Make a one-time upload link; the file lands in ~/inbox (or --to)"
    override val tier = Tier.READ
    override fun describe(call: Call) = call.arguments(arguments).description
    override val options = listOf(
        Opt("to", "DIR", "where uploads go (default ~/inbox)"),
        Opt("ttl", "DURATION", "how long the link works (default 1h, at most 7d)"),
        Opt("max-mb", "N", "largest upload accepted (default 500)"),
    )
    override val details = "Open the URL in a browser for an upload page, or: curl -T file.jpg <url>/file.jpg"

    private fun dir(call: Call) = call.arguments(arguments).directory.getOrThrow().value

    override fun tierFor(call: Call): Tier {
        val ownSandbox = findOwnSandbox(app, call)
        return FileLinkTier.forReceive(app.appFolders, dir(call), call.caller.connectionId, ownSandbox?.slot)
    }

    override suspend fun check(call: Call) {
        val dir = dir(call)
        val sandbox = findOwnSandbox(app, call)
        if (sandbox != null && !app.appFolders.isInsideSandboxHome(dir, sandbox.slot)) {
            throw Reasons.fail(Reason.FAILED, "Choose a folder in this agent's sandbox home.")
        }
        if (sandbox == null && !isInsideFrontLinkRoots(app.appFolders, dir, call)) {
            throw Reasons.fail(Reason.FAILED, "Choose a folder in this agent's home or shared storage.")
        }
    }

    override suspend fun run(call: Call): Int {
        val dir = dir(call)
        val input = call.arguments(arguments)
        val ttl = input.ttlMs.getOrThrow()
        val maxBytes = input.maxBytes.getOrThrow()
        val address = getFileLinkAddress(app)
        val sandbox = findOwnSandbox(app, call)
        val link = app.links.create(LinkKind.Known.UPLOAD, dir, sandbox?.id, ttl, true, maxBytes, call.caller.connectionId)
        call.activitySubject = ActivitySubject(linkId = link.id)
        call.emit(buildJsonObject {
            put("url", address.buildUploadUrl(link.token))
            put("dir", dir)
            put("expires", Instant.ofEpochMilli(link.expires).toString())
            address.uploadNote?.let { put("note", it) }
        })
        return Exit.OK
    }
}

class FilesLinks(private val app: BrokerApp) : Command() {
    override val name = "files links"
    override val summary = "List live share and upload links"
    override val tier = Tier.METADATA
    override val listing = true

    override suspend fun run(call: Call): Int {
        val connectionId = call.caller.connectionId
        app.links.deleteExpiredForConnection(connectionId)
        call.emitList(app.links.listLive(connectionId).map { l ->
            buildJsonObject {
                put("id", l.id)
                put("kind", l.kind.stored)
                put("path", l.path)
                put("expires", Instant.ofEpochMilli(l.expires).toString())
                put("once", l.once)
            }
        })
        return Exit.OK
    }
}

class FilesRevoke(private val app: BrokerApp) : Command() {
    override val arguments = ArgumentParser(FileLinkInput::parseRevoke)
    override val name = "files revoke"
    override val usage = "<id>|all"
    override val summary = "End a share or upload link early"
    override val tier = Tier.METADATA

    override suspend fun run(call: Call): Int {
        val target = call.arguments(arguments).target.getOrThrow()
        val n = when (target) {
            FileLinkInput.RevokeTarget.All -> app.links.revokeForConnection(call.caller.connectionId)
            is FileLinkInput.RevokeTarget.Id -> app.links.revoke(call.caller.connectionId, target.prefix)
        }
        call.out("revoked $n link${if (n == 1) "" else "s"}")
        return if (n > 0 || target is FileLinkInput.RevokeTarget.All) Exit.OK else Exit.FAILED
    }
}

class LocalCommand(override val name: String, override val usage: String, override val summary: String) : Command() {
    override val tier = Tier.METADATA
    override suspend fun run(call: Call): Int =
        throw CommandFailure(Exit.SOFTWARE, "'receptor $name' runs inside the shell; this receptor binary is out of date")
}
