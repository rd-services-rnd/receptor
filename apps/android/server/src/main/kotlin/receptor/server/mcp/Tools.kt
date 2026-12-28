package receptor.server.mcp

import receptor.shell.ExecResult
import receptor.shell.ImageCodec
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CompletableDeferred
import receptor.core.audit.ExecAuditDetail
import receptor.core.history.HistoryEvent
import receptor.core.history.RequestTrace
import receptor.core.mcp.ToolName
import receptor.core.catchAndRecordFailureRethrowingCancellation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import receptor.core.mcp.CallEnvironment
import receptor.core.mcp.ExecInput
import receptor.core.mcp.NoShell
import receptor.core.mcp.ReceptorCommandLine
import receptor.core.wire.CallGrantReply
import receptor.core.wire.CallTarget
import receptor.core.mcp.Principal
import receptor.core.mcp.ViewInput
import receptor.core.mcp.ToolContext
import receptor.core.mcp.ToolHost
import receptor.core.mcp.ToolInputException
import receptor.core.mcp.ToolResult
import receptor.core.mcp.jsonObjectOf
import receptor.core.sandbox.SandboxRun
import receptor.core.sandbox.SandboxSlot
import receptor.core.files.FrontHome
import receptor.shell.FrontHomes
import receptor.server.egress.EgressPolicyClient
import receptor.server.egress.EgressTracker
import receptor.server.files.FileViewer
import receptor.server.files.SharedFileCopies

class ReceptorTools(
    private val receptor: ReceptorRunner,
    private val audit: ToolAudit,
    private val grants: CallGrantIssuer,
    private val images: ImageCodec,
    private val scope: CoroutineScope? = null,
    private val busy: Busy = Busy.None,
    private val frontHomes: FrontHomes,
    private val ids: receptor.core.Ids,
    private val sandboxes: Sandboxes = Sandboxes.None,
    private val recordInputFailure: (String) -> Unit,
    private val egress: EgressTracker = EgressTracker(EgressPolicyClient.Closed, recordInputFailure),
    sharedFiles: SharedFileCopies? = null,
) : ToolHost {
    private val viewer = FileViewer(audit, images, frontHomes, sandboxes, sharedFiles)
    private val inSandbox = SandboxExec(sandboxes, recordFailure = recordInputFailure)

    override fun tools(principal: Principal) = listOf(ToolDefs.buildExec(principal.execMode), ToolDefs.VIEW)

    override suspend fun call(name: String, arguments: JsonObject, context: ToolContext): ToolResult = when (ToolName.find(name)) {
        ToolName.EXEC -> exec(ExecInput.parse(arguments), context)
        ToolName.VIEW -> view(arguments, ViewInput.parse(arguments, recordInputFailure), context)
        null -> throw ToolInputException("Unknown tool: $name")
    }

    private suspend fun view(arguments: JsonObject, input: ViewInput, context: ToolContext): ToolResult {
        val reply = createCallGrantOrNull(context.principal, VIEW_GRANT_LIFETIME_MS) ?: return NO_GRANT
        return when (reply) {
            is CallGrantReply.Refused -> ToolResult.text(reply.text, isError = true)
            is CallGrantReply.Granted -> try {
                when (val target = reply.target) {
                    CallTarget.Receptor -> viewer.view(input, context)
                    is CallTarget.Sandbox -> viewer.viewInSandbox(target.slot, arguments, input, context, reply.grant)
                }
            } finally {
                endCallGrant(reply.grant)
            }
        }
    }

    private suspend fun exec(input: ExecInput, context: ToolContext): ToolResult {
        val trace = coroutineContext[RequestTrace]
        trace?.work(HistoryEvent.Work.RUNNING)
        return try {
            runCommand(input, context)
        } finally {
            trace?.work(HistoryEvent.Work.FINISHED)
        }
    }

    private suspend fun runCommand(input: ExecInput, context: ToolContext): ToolResult {
        val call = ExecCall(input, context.principal, ids.short(10))
        return when (val reply = createCallGrantOrNull(call.principal, call.grantLifetimeMs) ?: return NO_GRANT) {
            is CallGrantReply.Refused -> refuseBeforeGrant(call, reply)
            is CallGrantReply.Granted -> when (val target = reply.target) {
                CallTarget.Receptor -> runReceptor(call, context, reply.grant)
                is CallTarget.Sandbox ->
                    if (input.isBackground) startSandboxJob(call, target.slot, reply.grant) else runInSandbox(call, context, target.slot, reply.grant)
            }
        }
    }

    private suspend fun runInSandbox(call: ExecCall, context: ToolContext, slot: SandboxSlot, grant: String): ToolResult {
        return runToTheEnd(
            call,
            context,
            grant,
            sandbox = slot,
        ) { environment, onTick, held ->
            inSandbox.runToTheEnd(slot, buildSandboxRun(call, environment, isBackground = false), onTick, held)
        }
    }

    private suspend fun runReceptor(call: ExecCall, context: ToolContext, grant: String): ToolResult {
        if (call.input.isBackground) return refuseWithoutShell(call, grant, NoShell.BACKGROUND)
        val line = when (val parsed = ReceptorCommandLine.parse(call.input.cmd)) {
            is ReceptorCommandLine.Refused -> return refuseWithoutShell(call, grant, parsed.what)
            is ReceptorCommandLine.Accepted -> parsed
        }
        return runToTheEnd(call, context, grant) { environment, onTick, held ->
            val folders = frontHomes.getFolders(FrontHome.parse(call.principal.connectionId))
            receptor.run(
                ReceptorRun(folders, line.argv, line.stdin, environment, call.principal, call.timeoutMs),
                onTick,
                held,
            )
        }
    }

    private suspend fun refuseWithoutShell(call: ExecCall, grant: String, what: String): ToolResult {
        endCallGrant(grant)
        val admission = audit.recordBeforeRunning(call.principal, ToolName.EXEC, call.detail, ExecAuditDetail.REFUSED_WITHOUT_SHELL)
        if (admission is ToolAdmission.Refused) return admission.toResult()
        val refusal = NoShell.buildRefusal(what)
        val result = ExecResult(refusal.code, NoShell.buildRefusalText(what), truncated = false, outputPath = null, durationMs = 0, timedOut = false)
        return buildToolResult(result, call.input.timeoutSeconds, summary = null)
    }

    private suspend fun refuseBeforeGrant(call: ExecCall, refusal: CallGrantReply.Refused): ToolResult {
        audit.record(call.principal, ToolName.EXEC, call.detail, ExecAuditDetail.buildRefusedOutcome(refusal.reason.key))
        val result = ExecResult(refusal.reason.exit, refusal.text, truncated = false, outputPath = null, durationMs = 0, timedOut = false)
        return buildToolResult(result, call.input.timeoutSeconds, summary = null)
    }

    private suspend fun startSandboxJob(call: ExecCall, slot: SandboxSlot, grant: String): ToolResult {
        val p = call.principal
        val detail = call.detail
        val timeoutS = call.input.timeoutSeconds
        val s = scope ?: run {
            endCallGrant(grant)
            throw ToolInputException("background jobs aren't available here")
        }
        recordBeforeRunningOrRefuse(p, detail, ExecAuditDetail.JOB_STARTING, grant)?.let { return it }
        val jobReported = CompletableDeferred<Unit>()
        val tracked = egress.beginBackground(slot, call.input.cmd, s, call.callId)
        busy.begin()
        val start = try {
            inSandbox.startJob(
                slot,
                buildSandboxRun(call, buildEnvironment(grant, call), isBackground = true),
                s,
                held = {
                    extendCallGrantWhileWaiting(call, grant) != null
                },
            ) {
                busy.end()
                s.launch {
                    tracked.finishAndReport()
                    endCallGrant(grant)
                    jobReported.await()
                    audit.record(p, ToolName.EXEC, detail, ExecAuditDetail.JOB_ENDED)
                }
            }
        } catch (e: Exception) {
            tracked.finishAndReport()
            endJobThatDidNotStart(p, detail, grant)
            throw e
        }
        val job = when (start) {
            is SandboxJobStart.Started -> start
            is SandboxJobStart.NotStarted -> {
                tracked.finishAndReport()
                endJobThatDidNotStart(p, detail, grant)
                return buildToolResult(start.result, timeoutS, summary = null)
            }
        }
        try {
            audit.record(p, ToolName.EXEC, detail, ExecAuditDetail.buildJobOutcome(job.id))
        } finally {
            jobReported.complete(Unit)
        }
        return ToolResult.text(
            "Started job ${job.id} (time limit $timeoutS s). Follow it with `receptor job wait ${job.id}`, " +
                "`receptor job log ${job.id}` or `receptor job kill ${job.id}`. Log: ${job.logPath}",
            structured = jsonObjectOf("job_id" to job.id, "log_path" to job.logPath),
        )
    }

    private suspend fun endJobThatDidNotStart(p: Principal, detail: String, grant: String) {
        busy.end()
        withContext(NonCancellable) {
            deleteCallGrant(grant)
            audit.record(p, ToolName.EXEC, detail, ExecAuditDetail.JOB_ENDED)
        }
    }

    private suspend fun recordBeforeRunningOrRefuse(p: Principal, detail: String, outcome: String, grant: String): ToolResult? {
        val admission = try {
            audit.recordBeforeRunning(p, ToolName.EXEC, detail, outcome)
        } catch (e: Exception) {
            endCallGrant(grant)
            throw e
        }
        val refusal = when (admission) {
            ToolAdmission.Recorded -> return null
            ToolAdmission.NotRecorded -> NOT_RECORDED
            is ToolAdmission.Refused -> admission.toResult()
        }
        endCallGrant(grant)
        return refusal
    }

    private suspend fun runToTheEnd(
        call: ExecCall,
        context: ToolContext,
        grant: String,
        sandbox: SandboxSlot? = null,
        run: suspend (environment: CallEnvironment, onTick: suspend (Long) -> Unit, held: suspend () -> Boolean) -> ExecResult,
    ): ToolResult {
        val p = call.principal
        val timeoutS = call.input.timeoutSeconds
        recordBeforeRunningOrRefuse(p, call.detail, ExecAuditDetail.STARTED, grant)?.let { return it }
        val tracked = sandbox?.let { egress.beginRun(it, call.input.cmd, call.callId) }
        busy.begin()
        var blockedLines: List<String> = emptyList()
        val result = try {
            run(
                buildEnvironment(grant, call),
                { elapsed ->
                    val waiting = extendCallGrantWhileWaiting(call, grant)
                    context.progress(if (waiting != null) "$waiting (${elapsed / 1000} s)" else "still running (${elapsed / 1000} s)")
                },
                { audit.waiting(p.connectionId, call.callId) != null },
            )
        } finally {
            blockedLines = withContext(NonCancellable) { tracked?.finishAndReport().orEmpty() }
            busy.end()
            endCallGrant(grant)
        }
        if (result.timedOut) coroutineContext[RequestTrace]?.timeout()
        audit.record(p, ToolName.EXEC, call.detail, ExecAuditDetail.buildExitOutcome(result.exitCode))
        val summary = recordInputFailure.catchAndRecordFailureRethrowingCancellation("Tool call summary failed") { audit.callSummary(call.callId) }.getOrNull()
        return buildToolResult(result, timeoutS, summary, blockedLines)
    }

    private fun buildToolResult(
        result: ExecResult,
        timeoutS: Int,
        summary: CallSummary?,
        blockedLines: List<String> = emptyList(),
    ): ToolResult {
        val footer = buildString {
            if (result.exitCode != 0) summary?.failureLine()?.let { append(it).append('\n') }
            summary?.batchHint()?.let { append(it).append('\n') }
            blockedLines.forEach { append(it).append('\n') }
            append("[exit ${result.exitCode}")
            if (result.timedOut) append(", timed out after $timeoutS s")
            append(", ${"%.1f".format(result.durationMs / 1000.0)} s")
            result.outputPath?.let { append(", full output: $it") }
            append("]")
        }
        val text = if (result.output.isEmpty()) footer else result.output.trimEnd('\n') + "\n" + footer
        return ToolResult.text(
            text,
            structured = jsonObjectOf(
                "exit_code" to result.exitCode,
                "output" to result.output,
                "truncated" to result.truncated,
                "output_path" to result.outputPath,
                "duration_ms" to result.durationMs,
            ),
            isError = result.exitCode != 0,
        )
    }

    private suspend fun createCallGrantOrNull(principal: Principal, lifetimeMs: Long): CallGrantReply? = try {
        grants.createCallGrant(principal, lifetimeMs)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        recordInputFailure("Exec grant creation failed")
        null
    }

    private suspend fun extendCallGrantWhileWaiting(call: ExecCall, grant: String): String? {
        val waiting = recordInputFailure.catchAndRecordFailureRethrowingCancellation("Tool waiting check failed") {
            audit.waiting(call.principal.connectionId, call.callId)
        }.getOrNull()
        if (waiting != null) extendCallGrant(grant, call.grantLifetimeMs)
        return waiting
    }

    private suspend fun extendCallGrant(grant: String, lifetimeMs: Long) {
        try {
            grants.extendCallGrant(grant, lifetimeMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordInputFailure("Exec grant extension failed")
        }
    }

    private suspend fun endCallGrant(grant: String) = withContext(NonCancellable) { deleteCallGrant(grant) }

    private suspend fun deleteCallGrant(grant: String) {
        try {
            grants.deleteCallGrant(grant)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recordInputFailure("Exec grant ending failed")
        }
    }

    private fun buildEnvironment(grant: String, call: ExecCall): CallEnvironment = CallEnvironment(grant, call.principal.clientName, call.callId)

    private fun buildSandboxRun(call: ExecCall, environment: CallEnvironment, isBackground: Boolean): SandboxRun =
        SandboxRun(call.input.cmd, call.input.cwd, call.timeoutMs, isBackground, environment)

    companion object {
        val NOT_RECORDED = ToolResult.text(
            "This call didn't run: the Receptor app couldn't record it. Try once more; if it keeps failing, ask the owner to check Receptor on the phone.",
            isError = true,
        )
        private val NO_GRANT = ToolResult.text(
            "This call didn't run: the Receptor app gave it no grant. Receptor may be paused, or this connection was disconnected on the phone.",
            isError = true,
        )
        private const val VIEW_GRANT_LIFETIME_MS = 60_000L
        const val DEFAULT_TIMEOUT_S = ExecInput.DEFAULT_TIMEOUT_SECONDS
        const val MAX_TIMEOUT_S = ExecInput.MAX_TIMEOUT_SECONDS
        const val DEFAULT_MAX_PX = ViewInput.DEFAULT_MAX_PX
        const val DEFAULT_LINES = ViewInput.DEFAULT_LINES
    }
}
