package app.receptor.broker.phone

import app.receptor.broker.BrokerApp
import receptor.core.Exit
import receptor.core.activity.ActivityItem
import receptor.core.activity.ActivitySubject
import receptor.core.audit.AuditAction
import receptor.core.cli.ArgumentParser
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandPath
import receptor.core.cli.Description
import receptor.core.cli.FileLinkInput
import receptor.core.cli.Opt
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.cli.Tier
import receptor.core.cli.UsageException
import receptor.core.cli.parseArgument
import receptor.core.files.DeviceTransfer
import receptor.core.files.FileLinkAddress
import receptor.core.files.FrontHome
import receptor.core.mcp.jsonObjectOf
import receptor.core.policy.Taint
import receptor.server.hosted.DeviceTransferClient
import java.io.File
import java.io.IOException
import java.io.InputStream

internal class FilesFetch(
    private val origin: () -> String?,
    private val isOwnFolder: (Call, String) -> Boolean,
    private val proof: (String) -> DeviceTransfer.Proof?,
    private val fetch: suspend (DeviceTransfer.Link, DeviceTransfer.Proof, suspend (DeviceTransfer.FileInfo, InputStream) -> Unit) -> Unit,
    private val mark: (String) -> Unit,
    private val record: (String, String, String) -> Unit,
) : Command() {
    constructor(app: BrokerApp) : this(
        { (getFileLinkAddress(app) as? FileLinkAddress.Gateway)?.origin },
        { call, dir ->
            val sandbox = findOwnSandbox(app, call)
            if (sandbox == null) app.appFolders.isInsideFrontHome(dir, FrontHome.parse(call.caller.connectionId))
            else app.appFolders.isInsideSandboxHome(dir, sandbox.slot)
        },
        { app.sessions.of(it).transferProof },
        DeviceTransferClient::fetch,
        { app.sessions.mark(it, Taint.ViewedFile) },
        { id, source, outcome -> app.audit.record(id, AuditAction.FILES_FETCH, source, outcome) },
    )

    override val name = "files fetch"
    override val usage = "<link>"
    override val summary = "Download a file from another device into ~/inbox"
    override val tier = Tier.READ
    override val options = listOf(Opt("to", "DIR", "folder in this agent's home"))
    override val arguments = ArgumentParser { args, context, failure ->
        parseArgument(failure) {
            if (args.positionals.size != 1 || args.all("to").size > 1) throw UsageException("Use files fetch <link> [--to DIR]")
            val dir = CommandPath.parse(args.opt("to") ?: FileLinkInput.DEFAULT_DIRECTORY, context).value
            val link = origin()?.let { DeviceTransfer.Link.find(it, args.positionals.single()) }
                ?: throw UsageException("Use a Receptor device link from this address.")
            Input(dir, link)
        }
    }

    class Input(val directory: String, val link: DeviceTransfer.Link)

    override suspend fun check(call: Call) {
        val input = call.arguments(arguments).getOrThrow()
        if (!isOwnFolder(call, input.directory)) throw Reasons.fail(Reason.FAILED, "Choose a folder in this agent's home.")
    }

    override fun describe(call: Call) = Description("Receive a file", done = call.extra[SOURCE]?.let { "Received a file from $it" })

    override suspend fun run(call: Call): Int {
        val input = call.arguments(arguments).getOrThrow()
        val id = call.caller.connectionId
        val credential = proof(id) ?: throw Reasons.fail(Reason.UNAVAILABLE, "Use this command through the device set.")
        try {
            fetch(input.link, credential) { info, stream ->
                val path = File(input.directory, info.name).path
                val source = info.source.value
                call.extra[SOURCE] = source
                mark(id)
                var outcome = "failed"
                try {
                    call.io.writeNewFile(path, stream)
                    outcome = "ok"
                    call.activitySubject = ActivitySubject(ActivityItem.File(path))
                } finally {
                    record(id, source, outcome)
                }
                call.emit(jsonObjectOf("path" to path, "source" to source))
            }
        } catch (_: IOException) {
            call.recordInputFailure("Device download failed")
            throw Reasons.fail(Reason.UNAVAILABLE, "Couldn't download the file.")
        }
        return Exit.OK
    }

    private companion object {
        const val SOURCE = "source"
    }
}
