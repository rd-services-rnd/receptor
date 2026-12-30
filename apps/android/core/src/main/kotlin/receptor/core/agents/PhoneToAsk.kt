package receptor.core.agents

sealed interface PhoneToAsk {
    data object OnlyPhone : PhoneToAsk
    data class Named(val label: String, val phrase: String) : PhoneToAsk
    data object NotIdentified : PhoneToAsk

    companion object {
        fun find(reply: AgentPhonesReply<List<ConnectedAgent>>?, appHost: String?): PhoneToAsk {
            val agents = (reply as? AgentPhonesReply.Answered)?.value.orEmpty().filter { it.appHost == appHost && it.isSignedIn }
            val agent = agents.firstOrNull { it.hasThisPhone }
            val phones = (agent ?: agents.singleOrNull())?.phones.orEmpty().filterNot { it.isSignedOut }
            val own = phones.firstOrNull { it.isThisPhone }
            return when {
                phones.isEmpty() || own != null && phones.size == 1 -> OnlyPhone
                own == null -> NotIdentified
                else -> name(own.copy(isRepeated = phones.count { it.name == own.name } > 1))
            }
        }

        private fun name(phone: ConnectedPhone): Named = when {
            !phone.hasPlainName -> Named("On ${phone.label}", "on the phone called '${phone.shownName}'${phone.handle}")
            phone.isRepeated -> Named("On ${phone.label}", "on my ${phone.label}")
            else -> Named("On my ${phone.label}", "on my ${phone.label}")
        }
    }
}
