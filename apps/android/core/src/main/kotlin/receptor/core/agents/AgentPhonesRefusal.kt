package receptor.core.agents

enum class AgentPhonesRefusal(val wire: String, val keepsTicket: Boolean = false) {
    NOT_LINKED("not_linked"),
    AGENT_GONE("agent_gone"),
    SIGNED_OUT("signed_out"),
    ALREADY_ADDED("already_added"),
    UNKNOWN_DEVICE("unknown_device"),
    FULL("full"),
    UPDATE_NEEDED("update_needed"),
    EXPIRED("expired"),
    NOT_APPROVED("not_approved"),
    OFFLINE("offline", keepsTicket = true),
    TRY_LATER("try_later", keepsTicket = true),
    ;

    companion object {
        const val FIELD = "error"

        fun find(wire: String?): AgentPhonesRefusal? = entries.firstOrNull { it.wire == wire }
    }
}
