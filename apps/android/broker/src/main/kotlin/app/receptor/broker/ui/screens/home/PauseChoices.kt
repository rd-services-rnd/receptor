package app.receptor.broker.ui.screens.home

import app.receptor.broker.R
import app.receptor.broker.ui.toCountedStringId
import receptor.core.auth.Connection

internal sealed interface PauseTarget {
    data object Everything : PauseTarget

    data class Agent(val id: String) : PauseTarget
}

internal object PauseChoices {
    fun findAgent(target: PauseTarget.Agent, agents: List<Connection>, pausedIds: Set<String>): Connection? =
        agents.firstOrNull { it.id == target.id && it.id !in pausedIds }

    fun resolve(choice: PauseTarget, agents: List<Connection>, pausedIds: Set<String>): PauseTarget = when (choice) {
        PauseTarget.Everything -> choice
        is PauseTarget.Agent -> if (findAgent(choice, agents, pausedIds) != null) choice else PauseTarget.Everything
    }

    fun findShownJobs(count: Int?): Int? = count?.takeIf { it > 0 }

    fun findShownTotalJobs(counts: List<Int?>): Int? =
        if (counts.any { it == null }) null else findShownJobs(counts.sumOf { it ?: 0 })

    fun buildEverythingLine(agentCount: Int, getText: (Int, List<Any>) -> String): String? =
        if (agentCount == 0) null
        else getText(toCountedStringId(R.string.pause_all_agents_one, R.string.pause_all_agents_other, agentCount), listOf(agentCount))

    fun buildRowLine(line: String?, jobs: Int?, getText: (Int, List<Any>) -> String): String? {
        val jobText = jobs?.let { getText(toCountedStringId(R.string.common_running_jobs_one, R.string.common_running_jobs_other, it), listOf(it)) }
        if (line == null || jobText == null) return line ?: jobText
        return getText(R.string.common_agent_line, listOf(line, jobText))
    }
}
