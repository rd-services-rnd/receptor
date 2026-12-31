package receptor.core.agents

sealed interface AddPhoneStep {
    data class Resume(val agent: ConnectedAgent) : AddPhoneStep
    data class Waiting(val agent: ConnectedAgent) : AddPhoneStep
    data class MaybeSamePhone(val agent: ConnectedAgent, val phone: ConnectedPhone) : AddPhoneStep
    data class AnotherPhone(val agent: ConnectedAgent, val phone: ConnectedPhone) : AddPhoneStep
    data class MaybeOneOfPhones(val agent: ConnectedAgent, val phones: List<ConnectedPhone>) : AddPhoneStep
    data class SeveralPhones(val agent: ConnectedAgent) : AddPhoneStep
    data object Reconnect : AddPhoneStep
    data object AddAgent : AddPhoneStep
    data object NotOnAccount : AddPhoneStep
    data object AddInAgents : AddPhoneStep
    data object ChooseInAgents : AddPhoneStep
    data object CheckFailed : AddPhoneStep

    companion object {
        fun decide(reply: AgentPhonesReply<List<ConnectedAgent>>, appHost: String, saysAdded: Boolean = false): AddPhoneStep = when (reply) {
            is AgentPhonesReply.Answered -> reply.value.filter { it.appHost == appHost }.let { if (it.isEmpty() && saysAdded) NotOnAccount else decide(it) }
            is AgentPhonesReply.Refused -> if (reply.reason == AgentPhonesRefusal.NOT_LINKED && !saysAdded) AddAgent else CheckFailed
            AgentPhonesReply.Unsupported -> if (saysAdded) AddInAgents else AddAgent
            AgentPhonesReply.Unclear -> CheckFailed
        }

        private fun decide(agents: List<ConnectedAgent>): AddPhoneStep {
            val signedIn = agents.filter { it.isSignedIn }
            signedIn.firstOrNull { it.hasThisPhone }?.let { return Resume(it) }
            return when {
                agents.isEmpty() -> AddAgent
                signedIn.isEmpty() -> Reconnect
                signedIn.size > 1 -> ChooseInAgents
                else -> decide(signedIn.single())
            }
        }

        private fun decide(agent: ConnectedAgent): AddPhoneStep {
            val others = agent.others
            val only = others.singleOrNull()
            return when {
                others.isEmpty() -> Waiting(agent)
                only == null -> others.filter { it.mayBeReplaced }.let { if (it.isEmpty()) SeveralPhones(agent) else MaybeOneOfPhones(agent, it) }
                only.mayBeReplaced -> MaybeSamePhone(agent, only)
                else -> AnotherPhone(agent, only)
            }
        }
    }
}
