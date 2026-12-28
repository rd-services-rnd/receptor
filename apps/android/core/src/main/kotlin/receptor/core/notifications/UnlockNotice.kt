package receptor.core.notifications

data class UnlockNotice(val title: String, val text: String) {
    companion object {
        const val WAIT_MS = 120_000L
        fun build(who: String) = UnlockNotice(
            "$who needs the phone unlocked",
            "Unlock it to let $who carry on. Nothing else happens until you do.",
        )
    }
}
