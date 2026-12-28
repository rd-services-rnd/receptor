package receptor.core.screen

enum class UnlockResult(val key: String, val done: String) {
    TYPED_PIN("unlocked", "Unlocked the phone with your PIN"),
    OWNER_UNLOCKED("unlocked", "Asked you to unlock the phone"),
    ALREADY_UNLOCKED("already", "Found the phone unlocked"),
    ;

    companion object {
        const val TITLE = "Unlock the phone"

        fun find(name: String?): UnlockResult? = entries.firstOrNull { it.name == name }
    }
}
