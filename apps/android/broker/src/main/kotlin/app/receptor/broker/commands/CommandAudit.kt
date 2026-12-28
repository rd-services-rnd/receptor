package app.receptor.broker.commands

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import receptor.core.Exit
import receptor.core.audit.AuditAction
import receptor.core.audit.CommandAuditDetail
import receptor.core.policy.Policy
import receptor.core.cli.Call
import receptor.core.cli.CommandFailure

fun BrokerApp.recordCommand(call: Call, exit: Int, failure: CommandFailure?) {
    val line = receptor.core.audit.ExecAuditDetail.forActivityFromCommandLine(Policy.commandLine(call))
    val d = BrokerLog.catchAndRecordFailure("Audit command description failed") { call.command.describe(call) }.getOrNull()
    val kind = when (call.command.tierFor(call)) {
        receptor.core.cli.Tier.OUTBOUND -> "left"
        receptor.core.cli.Tier.ACT -> "acted"
        else -> "read"
    }
    val text = receptor.core.audit.CommandAuditText.build(d?.done, isFailure = exit != 0) { verbFor(call.command.name, d) }
    val entry = audit.record(call.caller.connectionId, AuditAction.CMD, receptor.core.mcp.jsonObjectOf(
        "line" to line.take(500),
        "done" to text.done,
        "verb" to text.verb,
        "kind" to kind,
        "reason" to failure?.reason,
        "msg" to failure?.message?.take(300),
        "app" to d?.app,
        "ability" to Abilities.of(call, features)?.id?.key,
        CommandAuditDetail.BLOCKING_ABILITY_SWITCH to failure?.blockingAbilitySwitch?.key,
        "call" to call.caller.callId.ifEmpty { null },
        "undo" to call.extra["undo"],
    ).toString(), "exit $exit")
    if (exit == Exit.OK) call.activitySubject?.let { activityReferences.add(entry, it) }
    calls.step(call.caller.callId, exit == 0, line, failure?.let { f -> listOfNotNull(f.reason, f.message).joinToString(": ") })
    changed()
}
