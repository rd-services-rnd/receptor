package receptor.core.cli

enum class BusyCause {
    NOTIFICATION_LIMIT, WAIT_EXPIRED, IMMEDIATE;

    companion object {
        private const val WAIT_SUFFIX = " is being asked something on the phone, and this step ran out of time waiting."

        fun waitExpired(owner: String) = "$owner$WAIT_SUFFIX"

        fun fromMessage(message: String?): BusyCause = when {
            message == NotifPost.LIMIT_MESSAGE -> NOTIFICATION_LIMIT
            message?.endsWith(WAIT_SUFFIX) == true -> WAIT_EXPIRED
            else -> IMMEDIATE
        }
    }
}
