package receptor.core.apps

enum class UsageEventKind(val text: String) {
    APP_OPENED("app opened"),
    APP_LEFT("app left"),
    SCREEN_ON("screen on"),
    SCREEN_OFF("screen off"),
    LOCKED("locked"),
    UNLOCKED("unlocked"),
    SHUT_DOWN("shut down"),
    STARTED_UP("started up");

    val isAboutAnApp: Boolean get() = this == APP_OPENED || this == APP_LEFT
}

data class UsageEvent(val atMs: Long, val kind: UsageEventKind, val packageName: String? = null)

enum class UsageAppKind { APP, HOME_SCREEN, HIDDEN }
