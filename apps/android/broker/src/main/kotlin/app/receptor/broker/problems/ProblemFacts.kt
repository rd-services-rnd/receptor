package app.receptor.broker.problems

import app.receptor.broker.BrokerApp
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.connection.ShellControl
import app.receptor.broker.connection.getHomeLinkStatus
import app.receptor.broker.notify.UsagePause
import app.receptor.broker.notify.findUsagePause
import app.receptor.broker.ui.clock
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.broker.agents.listSignedOutAgentIds
import app.receptor.broker.modules.ModuleRow
import app.receptor.broker.modules.findModuleSection
import receptor.core.audit.LogAlteration
import receptor.core.auth.Connection
import receptor.core.connection.HomeLinkStatus
import receptor.core.doctor.ShellCondition
import receptor.core.modules.ModuleStatus
import receptor.core.prefs.StoredKey.Fixed
import receptor.core.problems.OwnerProblem
import receptor.core.problems.ProblemConcern

internal data class StoppedConnection(val didStart: Boolean)

internal data class NamedSubject(val id: String, val name: String)

internal data class ProblemFacts(
    val isPhoneNotLinked: Boolean = false,
    val stopped: StoppedConnection? = null,
    val signedOut: List<Connection> = emptyList(),
    val needingAccess: List<NamedSubject> = emptyList(),
    val blockedModules: List<NamedSubject> = emptyList(),
    val alteration: LogAlteration? = null,
    val usagePause: UsagePause? = null,
) {
    fun toProblems(): Set<OwnerProblem> = buildSet {
        if (isPhoneNotLinked) add(OwnerProblem(ProblemConcern.PHONE_NOT_LINKED))
        if (stopped != null) add(OwnerProblem(ProblemConcern.CONNECTION_STOPPED))
        signedOut.forEach { add(OwnerProblem(ProblemConcern.AGENT_SIGNED_OUT, it.id)) }
        needingAccess.forEach { add(OwnerProblem(ProblemConcern.ANDROID_ACCESS_OFF, it.id)) }
        blockedModules.forEach { add(OwnerProblem(ProblemConcern.MODULE_BLOCKED, it.id)) }
        alteration?.let { add(it.toProblem()) }
        usagePause?.let { add(it.toProblem()) }
    }
}

internal fun findLogAlteration(app: BrokerApp): LogAlteration? = LogAlteration.find(app.db.find(Fixed.LOG_CHECK).orEmpty())

internal fun LogAlteration.toProblem() = OwnerProblem(ProblemConcern.ACTIVITY_CHANGED, firstBadSeq?.toString().orEmpty())

internal fun UsagePause.toProblem() = OwnerProblem(ProblemConcern.USAGE_LIMIT, limit)

internal fun findStoppedConnection(condition: ShellCondition): StoppedConnection? = when (condition) {
    is ShellCondition.StartFailed -> StoppedConnection(didStart = false)
    is ShellCondition.Silent -> StoppedConnection(didStart = true)
    ShellCondition.Paused, ShellCondition.Starting, is ShellCondition.NotRunning, is ShellCondition.Reporting -> null
}

internal fun BrokerApp.listBlockedModules(): List<ModuleRow> =
    findModuleSection(modules.listInstalled()).orEmpty().filter { it.primary.status == ModuleStatus.Blocked }

internal fun BrokerApp.findCurrentUsagePause(): UsagePause? = notices.findUsageLimit()?.let { notice ->
    findUsagePause(notice.text, notice.at, clock.now(), { clock(this, it) }, ::getStringWithArgs)
}

internal fun BrokerApp.readProblemFacts(status: ShellControl.Status = shell.status()): ProblemFacts {
    val signedOutIds = auth.connections().let { listSignedOutAgentIds(this, it) }
    return ProblemFacts(
        isPhoneNotLinked = getHomeLinkStatus(status) == HomeLinkStatus.NotLinked,
        stopped = findStoppedConnection(status.condition),
        signedOut = auth.connections().filter { it.id in signedOutIds },
        needingAccess = Abilities.listNeedingAccess(this).map { NamedSubject(it.id.key, it.name) },
        blockedModules = listBlockedModules().map { NamedSubject(it.packageName, it.label) },
        alteration = findLogAlteration(this),
        usagePause = findCurrentUsagePause(),
    )
}
