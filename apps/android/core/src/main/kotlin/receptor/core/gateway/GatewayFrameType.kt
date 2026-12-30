package receptor.core.gateway

enum class GatewayFrameType(val wireName: String) {
    REQUEST("req"),
    CANCEL("cancel"),
    CREDIT("credit"),
    HEAD("head"),
    CHUNK("chunk"),
    END("end"),
    LIMIT("limit"),
    ROUTE("route"),
    OWNER("owner"),
    CONNECTION_READY("connection_ready"),
    CONNECTION_ENDED("connection_ended"),
    CONNECTION_AWAITED("connection_awaited"),
    ;

    companion object {
        const val FIELD = "t"

        fun find(wireName: String?): GatewayFrameType? = entries.firstOrNull { it.wireName == wireName }
    }
}
