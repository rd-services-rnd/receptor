package receptor.core.cli

enum class UnavailableCause(val message: String) {
    FRONT_APP_UNKNOWN("Couldn't tell which app is in front."),
    NO_LINK_ADDRESS("This phone has no address a link could point to."),
    ;

    companion object {
        fun find(message: String?): UnavailableCause? = entries.firstOrNull { it.message == message }
    }
}
