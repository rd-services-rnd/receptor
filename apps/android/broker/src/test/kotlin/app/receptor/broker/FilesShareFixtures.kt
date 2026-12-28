package app.receptor.broker

import app.receptor.broker.phone.FilesShare
import app.receptor.broker.remote.Links
import receptor.core.Clock
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Gate
import receptor.core.cli.Io
import receptor.core.cli.StdinLimit
import receptor.core.cli.Tier
import receptor.core.files.AppFolders
import receptor.core.files.FileLinkAddress
import receptor.core.files.LinkKind
import receptor.core.files.PathKind
import receptor.core.files.PathKindResult
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot
import java.io.OutputStream

internal class PathIo(
    private val pathKinds: Map<String, PathKind>,
    override val cwd: String? = null,
    override val home: String? = null,
    private val isAnswering: Boolean = true,
    private val stdinText: String? = null,
) : Io {
    val out = StringBuilder()
    val err = StringBuilder()
    val pathsAsked = mutableListOf<String>()
    override val clock = Clock { 0 }
    override suspend fun out(text: String) { out.append(text) }
    override suspend fun err(text: String) { err.append(text) }
    override suspend fun stdin() = stdinText?.toByteArray() ?: error("Unexpected stdin")
    override suspend fun copyStdin(to: OutputStream, limit: StdinLimit): Long = error("Unexpected stdin")
    override suspend fun writeFile(path: String, data: ByteArray): String = error("Unexpected file")
    override suspend fun readPathKind(path: String): PathKindResult {
        pathsAsked += path
        return if (isAnswering) PathKindResult.Answered(pathKinds[path] ?: PathKind.MISSING) else PathKindResult.Unanswered
    }
}

internal class FilesShareFixture(sandbox: SandboxSlot? = SandboxSlot.OFFLINE1, gate: Gate? = null, user: Int = 0) {
    val links = mutableListOf<Links.Link>()
    val tiersAsked = mutableListOf<Tier>()
    var contentStamp: String? = "before"
    val command = FilesShare(
        folders = AppFolders { "/data/user/$user/$it" },
        findOwnSandbox = { sandbox?.let { SandboxAssignment(it, 10123, "a1") } },
        getAddress = { FileLinkAddress.Direct("http://phone.test:8977") },
        createLink = { path, isSandbox, ttlMs, isOnce, connectionId, contentStamp, _ ->
            Links.Link("token${links.size}abcdefghijklmnop", LinkKind.Known.SHARE, path, isSandbox, ttlMs, isOnce, false, 0, connectionId, 0, contentStamp)
                .also { links += it }
        },
        requireContentStamp = { _, _ -> contentStamp },
    )
    val registry = CommandRegistry({}, gate ?: Gate { call -> tiersAsked += command.tierFor(call); null }).apply { add(command) }
    val caller = Caller("connection-1", "Test", "grant")
}
