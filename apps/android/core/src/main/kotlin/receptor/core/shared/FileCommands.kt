package receptor.core.shared

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.Exit
import receptor.core.activity.ActivityItem
import receptor.core.activity.ActivitySubject
import receptor.core.cli.ArgumentParser
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandPath
import receptor.core.cli.Description
import receptor.core.cli.Opt
import receptor.core.cli.SinceInput
import receptor.core.cli.Tier
import receptor.core.cli.UsageException
import receptor.core.cli.parseArgument
import receptor.core.items.EventClock
import receptor.core.items.ItemPage
import receptor.core.items.buildItem
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.time.ZoneId

class FilesList(private val files: ReachableFiles, private val getZone: () -> ZoneId, private val markUntrusted: suspend (Call) -> Unit) : Command() {
    override val name = "files list"
    override val usage = "[path]"
    override val summary = "Files Receptor can reach"
    override val tier = Tier.READ
    override val listing = true
    override val details = "Without a path it lists what the owner shared with you, then your own files."

    fun readsShared(call: Call): Boolean = call.args.positionals.firstOrNull()?.let(AgentPath::isShared) ?: true

    override fun describe(call: Call) = Description("List files", done = "Listed files")

    override suspend fun run(call: Call): Int {
        if (call.args.positionals.size > 1) throw UsageException("give one path")
        val zone = getZone()
        val sinceMs = SinceInput.parse(call.args, call.recordInputFailure).getOrThrow().toEpochMillis({ Long.MIN_VALUE }, call.io.clock::now) { zone }
        val records = listRecords(call, zone, sinceMs)
        markUntrusted(call)
        ItemPage.read(call) { records.take(it) }.emit(call) { it }
        return Exit.OK
    }

    private suspend fun listRecords(call: Call, zone: ZoneId, sinceMs: Long): List<JsonObject> {
        val id = call.caller.connectionId
        val path = call.args.positionals.singleOrNull()?.let { AgentPath.parse(it, call.io.home) }
        if (path == null) {
            val own = if (files.hasOwn(id)) listChildren(files.get(AgentPath.Own(emptyList()), id), zone, sinceMs) else emptyList()
            return listShared(id) + own
        }
        if (path is AgentPath.Shared && path.parts.isEmpty()) return listShared(id)
        val reached = files.get(path, id)
        return if (reached.facts.isFolder) listChildren(reached, zone, sinceMs) else listOf(buildRecord(reached.path, reached.facts, zone))
    }

    private fun listShared(connectionId: String): List<JsonObject> =
        files.listShared(connectionId).map { buildRecord(it.agentPath, it.isFolder) }

    private suspend fun listChildren(folder: ReachedFile, zone: ZoneId, sinceMs: Long): List<JsonObject> =
        folder.list().filter { it.modifiedMs == null || it.modifiedMs >= sinceMs }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            .map { buildRecord(folder.buildChildPath(it), it, zone) }

    private fun buildRecord(path: String, facts: FileFacts, zone: ZoneId): JsonObject = buildRecord(
        path, facts.isFolder, facts.sizeBytes.takeUnless { facts.isFolder }, facts.modifiedMs?.let { EventClock.format(it, zone) },
    )

    private fun buildRecord(path: String, isFolder: Boolean, sizeBytes: Long? = null, modified: String? = null): JsonObject = buildItem(
        "path" to JsonPrimitive(path), "kind" to JsonPrimitive(if (isFolder) "folder" else "file"),
        "size_bytes" to sizeBytes?.let(::JsonPrimitive), "modified" to modified?.let(::JsonPrimitive),
    )
}

class FilesRead(private val files: ReachableFiles, private val markUntrusted: (Call) -> Unit) : Command() {
    override val name = "files read"
    override val usage = "<path>"
    override val summary = "Read a file Receptor can reach"
    override val tier = Tier.READ
    override val details = "Prints a text file of up to $MAX_PRINTED_BYTES bytes. Use --out for anything else."
    override val options = listOf(Opt("out", "PATH", "where to save it"))
    override val arguments = ArgumentParser { args, context, failure ->
        parseArgument(failure) {
            val path = args.positionals.singleOrNull() ?: throw UsageException("give one path")
            Input(AgentPath.parse(path, context.home), args.opt("out")?.let { CommandPath.parse(it, context).value })
        }
    }

    class Input(val path: AgentPath, val outPath: String?)

    fun readsShared(call: Call): Boolean = call.args.positionals.firstOrNull()?.let(AgentPath::isShared) ?: true

    override fun describe(call: Call) = Description("Read a file", done = "Read a file")

    override suspend fun run(call: Call): Int {
        val input = call.arguments(arguments).getOrThrow()
        val file = files.get(input.path, call.caller.connectionId)
        if (file.facts.isFolder) throw FileReachText.buildFolder(file.path)
        markUntrusted(call)
        if (input.outPath == null) file.read { print(call, file, it) } else file.read { save(call, input.outPath, it) }
        call.activitySubject = ActivitySubject(buildActivityItem(call, input.path, file))
        return Exit.OK
    }

    private fun buildActivityItem(call: Call, path: AgentPath, file: ReachedFile): ActivityItem = when (path) {
        is AgentPath.Shared -> ActivityItem.SharedFile(file.path)
        is AgentPath.Own -> ActivityItem.File("${call.io.home}/${file.path}")
    }

    private suspend fun save(call: Call, outPath: String, stream: InputStream) {
        val counted = CountedStream(stream)
        call.io.writeNewFile(outPath, counted)
        call.out("${counted.countBytes} bytes written to $outPath")
    }

    private suspend fun print(call: Call, file: ReachedFile, stream: InputStream) {
        val bytes = ByteArrayOutputStream().also { it.write(stream.readNBytes(MAX_PRINTED_BYTES + 1)) }.toByteArray()
        if (bytes.size > MAX_PRINTED_BYTES) throw FileReachText.buildTooBig(file.path, maxOf(file.facts.sizeBytes ?: 0, bytes.size.toLong()))
        call.io.out(findText(bytes) ?: throw FileReachText.buildNotText(file.path, bytes.size.toLong()))
    }

    private fun findText(bytes: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().takeUnless { '\u0000' in it }
    } catch (notText: CharacterCodingException) {
        null
    }

    private class CountedStream(private val source: InputStream) : InputStream() {
        var countBytes = 0L
            private set

        override fun read(): Int = source.read().also { if (it >= 0) countBytes++ }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = source.read(buffer, offset, length).also { if (it > 0) countBytes += it }
    }

    companion object {
        const val MAX_PRINTED_BYTES = 64 * 1024
    }
}
