package receptor.core.wire

enum class TrafficPath(val key: String) {
    TAILNET("tailnet"),
    LOCAL("local"),
    PUBLIC("public"),
    ;

    val heartbeatKey get() = HEARTBEAT_PREFIX + key

    companion object {
        const val HEARTBEAT_PREFIX = "traffic_"
    }
}
