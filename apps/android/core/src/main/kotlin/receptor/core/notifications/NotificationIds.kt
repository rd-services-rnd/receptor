package receptor.core.notifications

object NotificationIds {
    const val UNLOCK = 41
    const val CAMERA = 42
    const val MODULE_UPDATES = 43
    const val PHONE_NOT_LINKED = 44
    const val CONNECTION_STOPPED = 45
    const val AGENT_SIGNED_OUT = 46
    const val ANDROID_ACCESS_OFF = 47
    const val MODULE_BLOCKED = 48
    const val ACTIVITY_CHANGED = 49
    const val USAGE_LIMIT = 50
    fun request(id: String): Int = id.hashCode()
    fun trigger(id: String): Int = ("trigger$id").hashCode()
    fun agentPaused(connectionId: String): Int = ("paused$connectionId").hashCode()
    fun fileRequest(connectionId: String): Int = ("fileRequest$connectionId").hashCode()
    fun permissionRequest(connectionId: String): Int = ("permissionRequest$connectionId").hashCode()
    fun agentConnected(connectionId: String): Int = ("agentConnected$connectionId").hashCode()
    fun accessCheckIn(connectionId: String): Int = ("accessCheckIn$connectionId").hashCode()
    fun accessStepDown(connectionId: String): Int = ("accessStepDown$connectionId").hashCode()
}
