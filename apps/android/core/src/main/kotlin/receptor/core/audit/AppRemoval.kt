package receptor.core.audit

enum class AppRemoval(val outcome: String) {
    OFF_ALLOWED_LIST("ok"),
    ASK_AGAIN("ask again"),
    ;

    companion object {
        fun toAppRemoval(isAllowed: Boolean): AppRemoval = if (isAllowed) OFF_ALLOWED_LIST else ASK_AGAIN

        fun toAppRemoval(outcome: String): AppRemoval = entries.firstOrNull { it.outcome == outcome } ?: OFF_ALLOWED_LIST
    }
}
