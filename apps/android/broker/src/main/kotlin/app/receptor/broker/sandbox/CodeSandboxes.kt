package app.receptor.broker.sandbox

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.StructStat
import app.receptor.androidkit.SandboxClient
import app.receptor.androidkit.openUpload
import app.receptor.broker.modules.AndroidModulePackages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import receptor.core.modules.ModuleAbility
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxBinder
import receptor.core.sandbox.SandboxCall
import receptor.core.sandbox.SandboxReadFile
import receptor.core.sandbox.SandboxRun
import receptor.core.sandbox.SandboxSlot
import receptor.core.sandbox.SandboxUsage
import receptor.core.sandbox.SandboxWriteFile
import receptor.core.wire.FileReply
import receptor.core.wire.SandboxAccess
import receptor.server.mcp.OpenedFile
import receptor.server.mcp.SandboxFileCreation
import receptor.server.mcp.SandboxStream
import receptor.server.mcp.SandboxUpload
import receptor.server.mcp.Sandboxes
import receptor.server.mcp.SandboxRunPlaces
import receptor.shell.SandboxCallWait
import receptor.shell.ShownFile

internal class CodeSandboxes(private val app: BrokerApp) : Sandboxes {
    override val runPlaces = SandboxRunPlaces()
    private val locks = SandboxSlot.entries.associateWith { Mutex() }
    private val runs = CodeRuns()
    private val packages = AndroidModulePackages(app)

    override fun findHome(slot: SandboxSlot) = app.appFolders.findSandboxHome(slot)

    private inner class Slot(val value: SandboxAssignment) {
        private val endpoint = app.modules.findSlotEndpoint(value.slot)
        private val runtime = app.modules.findCodeRuntime()
        val client = SandboxClient(app, value.slot, BrokerLog::recordFailure, BrokerLog::recordEvent, ::isCurrent)

        fun isCurrent(): Boolean =
            endpoint != null && runtime != null && endpoint.approvedTier >= ModuleAbility.Tier.ACT &&
                endpoint.service.packageName == value.slot.packageName && endpoint.service.className == SandboxBinder.MODULE_SERVICE &&
                app.modules.findSlotEndpoint(value.slot) == endpoint && app.modules.findCodeRuntime() == runtime &&
                app.peers.isSandboxPeer(value.slot, value.uid) && endpoint.isCurrent(packages) && runtime.isCurrent(packages)

        suspend fun wipe() = client.call(SandboxCall.WIPE) != null
    }

    fun canUse(value: SandboxAssignment) = Slot(value).isCurrent()

    private suspend fun <T> withAssignment(
        slot: SandboxSlot,
        access: SandboxAccess,
        call: suspend (Slot, SandboxOwner) -> T?,
    ): T? = locks.getValue(slot).withLock {
        val owner = app.findSandboxOwner(app.localFront, slot, access) ?: return@withLock null
        val target = Slot(owner.assignment)
        if (!target.isCurrent()) return@withLock null
        if (!app.sandboxPreparation.prepare(owner.connectionId, owner.assignment, target::wipe)) return@withLock null
        val current = app.findSandboxOwner(app.localFront, slot, access) ?: return@withLock null
        if (current.connectionId != owner.connectionId || current.assignment != owner.assignment || !target.isCurrent()) return@withLock null
        call(target, current)
    }

    override suspend fun startRun(slot: SandboxSlot, run: SandboxRun): SandboxStream? =
        withAssignment(slot, SandboxAccess.Grant(run.call.grant)) { target, owner ->
            val home = findHome(slot) ?: return@withAssignment null
            val connection = owner.connection ?: return@withAssignment null
            val value = owner.assignment
            val proxy = app.codeEgress.open(value)
            fun isCurrent() = app.connectionHost.isStarted && target.isCurrent() && !app.access.isPaused() && !app.agentPauses.isPaused(connection.id) &&
                app.sandboxes.listCurrent(slot)[connection.id] == value && app.auth.connectionForGrant(connection.grant)?.id == connection.id
            val attach = CodeAttachBinder.forBroker(app, connection, run.call.call, value, value.uid, ::isCurrent, home, run.timeoutMs)
            runs.start(value, run, proxy != null, ::isCurrent, attach) { json ->
                val held = target.client.startHeld(SandboxCall.RUN, json, !slot.hasInternet, proxy, attach) {
                    attach.isActive && app.callGrants.findSandboxGrant(run.call.grant, app.localFront, value) == connection.grant
                } ?: return@start null
                SandboxStream(held.input, held.output, held::close)
            }
        }

    override suspend fun view(slot: SandboxSlot, arguments: JsonObject, grant: String): ShownFile? =
        withAssignment(slot, SandboxAccess.Grant(grant)) { target, _ -> target.client.view(arguments) }

    override suspend fun openFile(sandbox: FileReply.Sandbox, path: String): OpenedFile? {
        val fd = withAssignment(sandbox.slot, SandboxAccess.Assignment(sandbox.assignment)) { target, _ ->
            target.client.call(SandboxCall.READ_FILE, SandboxReadFile(path).toJson())?.fd
        } ?: return null
        return OpenedFile(ParcelFileDescriptor.AutoCloseInputStream(fd), fd.statSize)
    }

    suspend fun readFileState(sandbox: FileReply.Sandbox, path: String): StructStat? {
        val fd = withAssignment(sandbox.slot, SandboxAccess.Assignment(sandbox.assignment)) { target, _ ->
            target.client.call(SandboxCall.READ_FILE, SandboxReadFile(path).toJson())?.fd
        } ?: return null
        return fd.use { Os.fstat(it.fileDescriptor) }
    }

    override suspend fun createFile(sandbox: FileReply.Sandbox, path: String): SandboxFileCreation {
        val access = SandboxAccess.Assignment(sandbox.assignment)
        val request = SandboxWriteFile(path).toJson()
        val answer = withAssignment(sandbox.slot, access) { target, _ -> target.client.call(SandboxCall.WRITE_FILE, request) }
            ?: return SandboxFileCreation.Unavailable
        if (answer.isFileCollision) return SandboxFileCreation.AlreadyExists
        return answer.openUpload(BrokerLog::recordFailure, { opened ->
            withAssignment(sandbox.slot, access) { target, _ ->
                target.client.withAnswer(SandboxCall.DISCARD_FILE, request, opened) { it != null }
            } == true
        }) { output, discard, close -> SandboxFileCreation.Created(SandboxUpload(output, discard, close)) }
            ?: SandboxFileCreation.Unavailable
    }

    suspend fun readUsage(value: SandboxAssignment): SandboxUsage? =
        withAssignment(value.slot, SandboxAccess.Assignment(value.id)) { target, _ ->
            target.client.call(SandboxCall.USAGE)?.json?.let { json ->
                BrokerLog.catchAndRecordFailure("Sandbox usage answer unreadable") { SandboxUsage.parse(json) }.getOrNull()
            }
        }

    fun closeSlot(slot: SandboxSlot) = runs.closeWhere { it.slot == slot }

    fun closeAll() = runs.closeWhere { true }

    fun closeObsolete() = runs.closeObsolete()

    fun stop(value: SandboxAssignment, onResult: (Boolean) -> Unit) {
        runs.closeWhere { it == value }
        app.scope.launch(Dispatchers.IO) {
            val result = BrokerLog.catchAndRecordFailureRethrowingCancellation("Code sandbox stop failed") {
                SandboxCallWait.await(app.scope) {
                    locks.getValue(value.slot).withLock {
                        runs.closeWhere { it == value }
                        app.codeEgress.close(value)
                        val prepared = app.sandboxStore.findPrepared(value.slot)
                        (prepared != null && prepared != value.id) || Slot(value).client.call(SandboxCall.STOP_ALL) != null
                    }
                }
            }.getOrNull()
            val stopped = result is SandboxCallWait.Outcome.Answered && result.value
            if (!stopped) BrokerLog.recordFailure("Code sandbox stop was not acknowledged")
            onResult(stopped)
        }
    }

    suspend fun moveHome(from: SandboxAssignment, to: SandboxAssignment): Boolean =
        BrokerLog.catchAndRecordFailureRethrowingCancellation("Code sandbox home move failed") {
            val (first, second) = listOf(from.slot, to.slot).sortedBy { it.ordinal }
            locks.getValue(first).withLock {
                locks.getValue(second).withLock {
                    val source = Slot(from)
                    val target = Slot(to)
                    source.isCurrent() && target.isCurrent() && app.sandboxPreparation.move(from, to, target::wipe) {
                        source.client.copyHomeTo(target.client)
                    }
                }
            }
        }.getOrDefault(false)
}
