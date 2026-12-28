package app.receptor.broker.problems

import app.receptor.broker.R
import app.receptor.broker.ui.screens.agent.EndedAccess
import receptor.core.auth.Connection
import receptor.core.problems.ProblemConcern
import receptor.core.toAndList

internal data class ProblemWords(val title: String, val text: String?) {
    companion object {
        fun find(concern: ProblemConcern, facts: ProblemFacts, getText: (Int, List<Any>) -> String): ProblemWords? = when (concern) {
            ProblemConcern.PHONE_NOT_LINKED -> buildNotLinked(getText).takeIf { facts.isPhoneNotLinked }
            ProblemConcern.CONNECTION_STOPPED -> facts.stopped?.let { buildStopped(it, getText) }
            ProblemConcern.AGENT_SIGNED_OUT -> facts.signedOut.ifEmpty { null }?.let { buildSignedOut(it, getText) }
            ProblemConcern.ANDROID_ACCESS_OFF -> facts.needingAccess.map { it.name }.ifEmpty { null }?.let { buildNeedsAccess(it, getText) }
            ProblemConcern.MODULE_BLOCKED -> facts.blockedModules.map { it.name }.ifEmpty { null }?.let { buildModuleBlocked(it, getText) }
            ProblemConcern.ACTIVITY_CHANGED -> facts.alteration?.let { buildActivityChanged(getText) }
            ProblemConcern.USAGE_LIMIT -> facts.usagePause?.let { ProblemWords(it.notice.title, it.notice.body) }
        }

        fun buildNotLinked(getText: (Int, List<Any>) -> String) =
            ProblemWords(getText(R.string.problem_not_linked_title, emptyList()), getText(R.string.problem_not_linked_text, emptyList()))

        fun buildStopped(stopped: StoppedConnection, getText: (Int, List<Any>) -> String): ProblemWords {
            val title = if (stopped.didStart) R.string.problem_connection_stopped else R.string.problem_connection_start_failed
            return ProblemWords(getText(title, emptyList()), getText(R.string.problem_connection_text, emptyList()))
        }

        fun buildSignedOut(agents: List<Connection>, getText: (Int, List<Any>) -> String): ProblemWords {
            val text = agents.singleOrNull()?.let { EndedAccess.toEndedAccess(it).text } ?: R.string.problem_signed_out_many_text
            return ProblemWords(getText(R.string.agent_signed_out_title, listOf(agents.map { it.name }.toAndList())), getText(text, emptyList()))
        }

        fun buildNeedsAccess(abilities: List<String>, getText: (Int, List<Any>) -> String): ProblemWords =
            ProblemWords(
                getText(R.string.home_ability_needs_access, listOf(abilities.joinToString())),
                getText(if (abilities.size == 1) R.string.problem_needs_access_text else R.string.problem_needs_access_many_text, emptyList()),
            )

        fun buildModuleBlocked(modules: List<String>, getText: (Int, List<Any>) -> String): ProblemWords =
            if (modules.size == 1) {
                ProblemWords(getText(R.string.problem_module_blocked_title, modules), getText(R.string.problem_module_blocked_text, emptyList()))
            } else {
                ProblemWords(getText(R.string.problem_module_blocked_many_title, listOf(modules.toAndList())), getText(R.string.problem_module_blocked_many_text, emptyList()))
            }

        fun buildActivityChanged(getText: (Int, List<Any>) -> String) =
            ProblemWords(getText(R.string.problem_activity_changed_title, emptyList()), getText(R.string.problem_activity_changed_text, emptyList()))
    }
}
