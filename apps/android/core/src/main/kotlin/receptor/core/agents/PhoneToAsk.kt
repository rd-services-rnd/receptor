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
                else -> name(own, isRepeated = phones.count { it.name == own.name } > 1)
            }
        }

        private fun name(phone: ConnectedPhone, isRepeated: Boolean): Named {
            val handle = if (isRepeated) " (${phone.device})" else ""
            val name = phone.name.filterNot(Char::isISOControl)
            return when {
                !phone.hasPlainName -> Named("On “$name”$handle", "on the phone called '$name'$handle")
                isRepeated -> Named("On $name$handle", "on my $name$handle")
                else -> Named("On my $name", "on my $name")
            }
        }
    }
}
