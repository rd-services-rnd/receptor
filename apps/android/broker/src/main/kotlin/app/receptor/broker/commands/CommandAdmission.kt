package app.receptor.broker.commands

import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.CallingAgent
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.phone.LocalCommand
import kotlinx.coroutines.withContext
import receptor.core.Exit
import receptor.core.auth.CallGrants
import receptor.core.auth.Connection
import receptor.core.cli.Call
import receptor.core.cli.Caller
import receptor.core.cli.CommandFailure
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Io
import receptor.core.mcp.ToolRefusalText
import receptor.core.policy.AgentSettings
import receptor.core.sandbox.SandboxAssignment
import receptor.core.wire.PeerApp
import receptor.core.wire.PeerInstance

data class CodeRunContext(
    val connectionId: String,
    val connectionGrant: String,
    val callId: String,
    val assignment: SandboxAssignment,
    val slotHome: String,
    val isRunLive: () -> Boolean,
)

class CommandAdmission(
    private val callGrants: CallGrants,
    private val findConnectionForGrant: (String) -> Connection?,
    private val findAgent: (String) -> AgentSettings?,
    private val findSandbox: (String) -> SandboxAssignment?,
    private val isAgentPaused: (String) -> Boolean,
    private val getOwnerName: () -> String,
    private val isPaused: () -> Boolean,
    private val findAgentPauseRefusal: (Caller) -> CommandFailure?,
    private val getCommands: () -> CommandRegistry,
    private val recordCommand: (Call, Int, CommandFailure?) -> Unit,
) {
    constructor(app: BrokerApp) : this(
        callGrants = app.callGrants,
        findConnectionForGrant = { app.auth.connectionForGrant(it) },
        findAgent = { OwnerPermissions.findAgent(app, it)?.settings },
        findSandbox = { app.sandboxStore.find(it) },
        isAgentPaused = { app.agentPauses.isPaused(it) },
        getOwnerName = { app.prefs.ownerName },
        isPaused = { app.access.isPaused() },
        findAgentPauseRefusal = { app.policy.findAgentPauseRefusal(it) },
        getCommands = { app.commands },
        recordCommand = app::recordCommand,
    )

    private sealed interface Decision {
        data class Admitted(val connection: Connection?, val caller: Caller) : Decision
        data class Refused(val exitCode: Int) : Decision
    }

    suspend fun dispatch(
        argv: List<String>,
        grant: String,
        callId: String,
        presenter: PeerInstance,
        io: Io,
        checkLocal: Boolean = false,
    ): Int {
        val admitted = when (val decision = admit(argv, grant, callId, presenter, io)) {
            is Decision.Refused -> return decision.exitCode
            is Decision.Admitted -> decision
        }
        if (checkLocal) return checkLocalCommand(argv, admitted, io)
        return execute(argv, admitted, io)
    }

    suspend fun dispatchCode(
        argv: List<String>,
        run: CodeRunContext,
        io: Io,
    ): Int {
        val admitted = when (val decision = admitCode(run, io)) {
            is Decision.Refused -> return decision.exitCode
            is Decision.Admitted -> decision
        }
        if (isLocalPreflight(argv)) return checkLocalCommand(argv, admitted, io)
        return execute(argv, admitted, io)
    }

    private suspend fun execute(argv: List<String>, admitted: Decision.Admitted, io: Io): Int =
        withContext(CallingAgent.toContextElement(admitted.connection?.id, findAgent)) {
            getCommands().dispatch(argv, admitted.caller, io) { call, exit, failure ->
                if (admitted.connection != null) recordCommand(call, exit, failure)
            }
        }

    internal suspend fun checkActiveCaller(
        argv: List<String>,
        grant: String,
        callId: String,
        presenter: PeerInstance,
        io: Io,
    ): Int {
        val admitted = when (val decision = admit(argv, grant, callId, presenter, io)) {
            is Decision.Refused -> return decision.exitCode
            is Decision.Admitted -> decision
        }
        return checkAgentPause(admitted, io) ?: if (admitted.connection != null) Exit.OK else Exit.DENIED
    }

    private suspend fun admit(
        argv: List<String>,
        grant: String,
        callId: String,
        presenter: PeerInstance,
        io: Io,
    ): Decision {
        val resolved = callGrants.resolve(grant, presenter)
        val candidate = (resolved as? CallGrants.Resolution.Active)?.let { findConnectionForGrant(it.connectionGrant) }
        val agent = candidate?.let { findAgent(it.id) }
        val assignment = candidate?.let { findSandbox(it.id) }
        val isCurrent = when (val peer = presenter.peer.app) {
            PeerApp.Front -> agent?.code?.runsCode == false || candidate?.let { isAgentPaused(it.id) } == true
            is PeerApp.Sandbox -> assignment != null && assignment.peer == presenter.peer &&
                assignment.id == resolved.assignmentId &&
                agent?.code?.let { SandboxAssignment.fits(peer.slot, it) } == true
        }
        val connection = candidate?.takeIf { isCurrent }
        val resolution = if (candidate != null && !isCurrent) CallGrants.Resolution.Ended else resolved
        val open = argv.isEmpty() || argv.first() in OPEN_COMMANDS
        if (connection == null && (!open || resolution == CallGrants.Resolution.Ended)) {
            val owner = getOwnerName()
            val paused = isPaused()
            val text = when {
                paused -> "receptor: paused: $owner paused Receptor on the phone.\nhint: Nothing will work until they resume it in the Receptor app.\n"
                resolution == CallGrants.Resolution.Ended -> "receptor: this call's grant has ended.\nhint: Each exec call and trigger run has its own grant, which stops working when it ends.\n"
                else -> "receptor: this connection was disconnected on the phone.\nhint: Sign in again; $owner approves it on the phone.\n"
            }
            io.err(text)
            return Decision.Refused(if (paused) Exit.UNAVAILABLE else Exit.DENIED)
        }
        val caller = connection?.let { Caller(it.id, it.name, grant, callId, signInId = receptor.core.sha256B64Url(it.grant)) }
            ?: Caller("none", "none", "")
        return Decision.Admitted(connection, caller)
    }

    private suspend fun admitCode(run: CodeRunContext, io: Io): Decision {
        val owner = getOwnerName()
        if (isPaused()) {
            io.err("receptor: paused: $owner paused Receptor on the phone.\nhint: Nothing will work until they resume it in the Receptor app.\n")
            return Decision.Refused(Exit.UNAVAILABLE)
        }
        if (!run.isRunLive()) {
            io.err(RUN_ENDED_TEXT)
            return Decision.Refused(Exit.DENIED)
        }
        val candidate = findConnectionForGrant(run.connectionGrant)?.takeIf { it.id == run.connectionId }
        if (candidate == null) {
            io.err("receptor: this connection was disconnected on the phone.\nhint: Sign in again; $owner approves it on the phone.\n")
            return Decision.Refused(Exit.DENIED)
        }
        val agent = findAgent(candidate.id)
        val assignment = findSandbox(candidate.id)
        val isCurrent = assignment != null &&
            assignment == run.assignment &&
            agent?.code?.let { SandboxAssignment.fits(run.assignment.slot, it) } == true
        if (!isCurrent) {
            io.err(RUN_ENDED_TEXT)
            return Decision.Refused(Exit.DENIED)
        }
        val caller = Caller(candidate.id, candidate.name, grant = "", callId = run.callId, signInId = receptor.core.sha256B64Url(candidate.grant))
        return Decision.Admitted(candidate, caller)
    }

    private fun isLocalPreflight(argv: List<String>): Boolean =
        argv == listOf(VERSION_FLAG) || getCommands().match(argv)?.first is LocalCommand

    private suspend fun checkLocalCommand(argv: List<String>, admitted: Decision.Admitted, io: Io): Int {
        checkAgentPause(admitted, io)?.let { return it }
        return if (admitted.connection != null && isLocalPreflight(argv)) Exit.OK else Exit.DENIED
    }

    private suspend fun checkAgentPause(admitted: Decision.Admitted, io: Io): Int? {
        val failure = findAgentPauseRefusal(admitted.caller) ?: return null
        io.err(ToolRefusalText.build(failure))
        return failure.code
    }

    companion object {
        const val VERSION_FLAG = "--version"
        private const val RUN_ENDED_TEXT =
            "receptor: this call's grant has ended.\nhint: Each exec call and trigger run has its own grant, which stops working when it ends.\n"
        private val OPEN_COMMANDS = setOf("help", "--help", "-h", "skill")
    }
}
