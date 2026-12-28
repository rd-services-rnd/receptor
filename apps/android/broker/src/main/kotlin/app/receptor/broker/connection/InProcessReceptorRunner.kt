package app.receptor.broker.connection

import app.receptor.broker.BrokerApp
import app.receptor.broker.commands.InProcessCommands
import receptor.core.wire.PeerInstance
import receptor.server.mcp.ReceptorRun
import receptor.server.mcp.ReceptorRunner
import receptor.shell.ExecResult

class InProcessReceptorRunner(
    private val commands: InProcessCommands,
    private val presenter: PeerInstance,
) : ReceptorRunner {
    constructor(app: BrokerApp) : this(InProcessCommands(app), app.localFront)

    override suspend fun run(
        run: ReceptorRun,
        onTick: suspend (elapsedMs: Long) -> Unit,
        held: suspend () -> Boolean,
    ): ExecResult = commands.run(
        folders = run.folders,
        argv = run.argv,
        stdin = run.stdin,
        grant = run.environment.grant,
        callId = run.environment.call,
        presenter = presenter,
        timeoutMs = run.timeoutMs,
        onTick = onTick,
        held = held,
    )
}
