package receptor.core.prefs

enum class SetupStep(val key: String) {
    NOTIFICATIONS("notifications"),
    LOCK_SCREEN("fullscreen"),
    BACKGROUND("battery"),
    TILE("tile"),
    BACKGROUND_CARD("background_card"),
}
