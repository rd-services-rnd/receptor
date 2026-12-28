package receptor.core.activity

import receptor.core.audit.AuditActor
import receptor.core.auth.Connection

object ActivityWho {
    sealed interface Label {
        data object Everyone : Label
        data class Agent(val name: String) : Label
        data object RemovedAgent : Label
        data object Owner : Label
        data object Receptor : Label
    }

    data class Option(val actor: String?, val label: Label)

    fun findLabel(whoChosen: String?, connections: List<Connection>): Label = when (whoChosen) {
        null -> Label.Everyone
        AuditActor.OWNER -> Label.Owner
        AuditActor.SYSTEM -> Label.Receptor
        else -> connections.firstOrNull { it.id == whoChosen }?.let { Label.Agent(it.name) } ?: Label.RemovedAgent
    }

    fun buildOptions(whoChosen: String?, connections: List<Connection>): List<Option> {
        val removed = whoChosen?.takeIf { findLabel(it, connections) == Label.RemovedAgent }
        return buildList {
            add(Option(null, Label.Everyone))
            connections.forEach { add(Option(it.id, Label.Agent(it.name))) }
            if (removed != null) add(Option(removed, Label.RemovedAgent))
            add(Option(AuditActor.OWNER, Label.Owner))
            add(Option(AuditActor.SYSTEM, Label.Receptor))
        }
    }
}
