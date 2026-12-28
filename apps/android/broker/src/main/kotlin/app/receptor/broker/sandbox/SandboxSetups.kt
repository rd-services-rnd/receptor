package app.receptor.broker.sandbox

import app.receptor.broker.agents.AgentWrite
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import receptor.core.policy.CodeAccess
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxPlan
import receptor.core.sandbox.SandboxSlot
import java.util.concurrent.ConcurrentHashMap

class SandboxSetups(
    private val scope: CoroutineScope,
    private val assignments: SandboxAssignments,
    private val steps: Steps,
    private val changed: () -> Unit,
    private val recordFailure: (String) -> Unit,
) {
    fun interface Steps {
        suspend fun moveFiles(from: SandboxAssignment, to: SandboxAssignment): Boolean
    }

    sealed interface Progress {
        data object MovingFiles : Progress
        data class Failed(val failure: Failure) : Progress
    }

    enum class Failure(val isRetryable: Boolean = true) {
        NO_SLOT,
        MOVE,
        STOPPED,
        AGENT_CHANGED(isRetryable = false),
    }

    private class Run(val slot: SandboxSlot, val job: Job)

    private class RetryRequest(val targetCode: CodeAccess, val write: AgentWrite)

    private val progress = ConcurrentHashMap<String, Progress>()
    private val runs = mutableMapOf<String, Run>()
    private val retryRequests = mutableMapOf<String, RetryRequest>()

    fun findProgress(connectionId: String): Progress? = progress[connectionId]

    @Synchronized
    fun isRunning(connectionId: String): Boolean = connectionId in runs

    @Synchronized
    fun canRetry(connectionId: String): Boolean = !isRunning(connectionId) && connectionId in retryRequests

    @Synchronized
    fun showNoSlot(connectionId: String, code: CodeAccess, write: AgentWrite) {
        if (isRunning(connectionId)) return
        retryRequests[connectionId] = RetryRequest(code, write)
        progress[connectionId] = Progress.Failed(Failure.NO_SLOT)
        changed()
    }

    @Synchronized
    fun clearFailure(connectionId: String) {
        if (progress[connectionId] is Progress.Failed) progress.remove(connectionId)
        retryRequests.remove(connectionId)
        changed()
    }

    @Synchronized
    fun start(connectionId: String, plan: SandboxPlan.Ready, write: AgentWrite): Boolean {
        if (isRunning(connectionId)) return false
        val targetCode = if (plan.slot.hasInternet) CodeAccess.ONLINE else CodeAccess.OFFLINE
        if (!assignments.reserve(connectionId, plan.slot)) {
            retryRequests[connectionId] = RetryRequest(targetCode, write)
            progress[connectionId] = Progress.Failed(Failure.NO_SLOT)
            changed()
            return false
        }
        retryRequests.remove(connectionId)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val own = coroutineContext.job
            try {
                runOrStop(connectionId, own, plan, write)?.let { showRunFailure(connectionId, own, targetCode, write, it) }
            } finally {
                end(connectionId, own)
            }
        }
        runs[connectionId] = Run(plan.slot, job)
        progress[connectionId] = Progress.MovingFiles
        changed()
        job.start()
        return true
    }

    @Synchronized
    fun retry(connectionId: String): Boolean {
        if (isRunning(connectionId)) return false
        val request = retryRequests[connectionId] ?: return false
        return retryWith(connectionId, request)
    }

    @Synchronized
    fun cancel(connectionId: String) {
        val run = runs.remove(connectionId)
        val hadRetry = retryRequests.remove(connectionId) != null
        val hadProgress = progress.remove(connectionId) != null
        if (run != null) {
            run.job.cancel()
            assignments.release(connectionId, run.slot)
        }
        if (run != null || hadRetry || hadProgress) changed()
    }

    private fun isCurrent(connectionId: String, job: Job): Boolean = runs[connectionId]?.job == job

    private fun retryWith(connectionId: String, request: RetryRequest): Boolean =
        when (val plan = assignments.getPlan(connectionId, request.targetCode)) {
            is SandboxPlan.Ready -> start(connectionId, plan, request.write)
            is SandboxPlan.Refuse -> {
                retryRequests[connectionId] = RetryRequest(request.targetCode, request.write)
                progress[connectionId] = Progress.Failed(Failure.NO_SLOT)
                changed()
                false
            }
            SandboxPlan.NotNeeded -> {
                retryRequests.remove(connectionId)
                progress.remove(connectionId)
                changed()
                false
            }
        }

    @Synchronized
    private fun showStep(connectionId: String, job: Job, step: Progress) {
        if (!isCurrent(connectionId, job)) return
        progress[connectionId] = step
        changed()
    }

    @Synchronized
    private fun showRunFailure(connectionId: String, job: Job, targetCode: CodeAccess, write: AgentWrite, failure: Failure) {
        if (!isCurrent(connectionId, job)) return
        if (failure != Failure.AGENT_CHANGED) recordFailure("Sandbox setup failed")
        if (failure.isRetryable) retryRequests[connectionId] = RetryRequest(targetCode, write)
        else retryRequests.remove(connectionId)
        progress[connectionId] = Progress.Failed(failure)
    }

    @Synchronized
    private fun end(connectionId: String, job: Job) {
        if (!isCurrent(connectionId, job)) return
        assignments.release(connectionId, runs.getValue(connectionId).slot)
        runs.remove(connectionId)
        if (progress[connectionId] !is Progress.Failed) progress.remove(connectionId)
        changed()
    }

    private suspend fun runOrStop(connectionId: String, job: Job, plan: SandboxPlan.Ready, write: AgentWrite): Failure? = try {
        run(connectionId, job, plan, write)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        recordFailure("Sandbox setup stopped on an error")
        Failure.STOPPED
    }

    private suspend fun run(connectionId: String, job: Job, plan: SandboxPlan.Ready, write: AgentWrite): Failure? {
        val target = assignments.buildTarget(connectionId, plan.slot) ?: return Failure.NO_SLOT
        val sourceSlot = plan.filesFrom
        if (sourceSlot == null) return finishSwitch(assignments.switchTo(connectionId, target, write.saveIfUnchanged), write, Failure.NO_SLOT)
        val from = assignments.findOwn(connectionId)?.takeIf { it.slot == sourceSlot } ?: return Failure.MOVE
        showStep(connectionId, job, Progress.MovingFiles)
        if (!steps.moveFiles(from, target)) return Failure.MOVE
        return finishSwitch(assignments.switchMovedHome(connectionId, from, target, write.saveIfUnchanged), write, Failure.MOVE)
    }

    private fun finishSwitch(outcome: SandboxAssignments.SwitchOutcome, write: AgentWrite, slotTaken: Failure): Failure? {
        when (outcome) {
            SandboxAssignments.SwitchOutcome.SWITCHED -> write.onSaved()
            SandboxAssignments.SwitchOutcome.SLOT_TAKEN -> return slotTaken
            SandboxAssignments.SwitchOutcome.NOT_SAVED -> {
                recordFailure("Sandbox setup ended without saving because its agent changed")
                return Failure.AGENT_CHANGED
            }
        }
        return null
    }
}
