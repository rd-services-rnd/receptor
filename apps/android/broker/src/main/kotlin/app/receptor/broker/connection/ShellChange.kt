package app.receptor.broker.connection

enum class ShellChange {
    NOW,
    AFTER_REPLY,
    ;

    companion object {
        const val AFTER_REPLY_DELAY_MS = 2_000L
    }
}
