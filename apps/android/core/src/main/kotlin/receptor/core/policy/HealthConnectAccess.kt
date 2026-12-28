package receptor.core.policy

import receptor.core.cli.Reason
import receptor.core.cli.Reasons

object HealthConnectAccess {
    data class Node(val text: String, val topPx: Int, val isSwitch: Boolean = false)

    sealed interface Refusal {
        val text: String

        data object NotEnglish : Refusal {
            override val text = "Agents can't act in Health Connect unless the phone is set to English"
        }

        data class Guarded(override val text: String) : Refusal

        fun toFailure(owner: String) = when (this) {
            NotEnglish -> Reasons.fail(Reason.NEVER, "$text.",
                "Read health data with `receptor health read`. To work in Health Connect's screens, $owner can set the phone to English.")
            is Guarded -> Reasons.fail(Reason.NEVER, "$text. Agents can never press that, whatever $owner says.",
                "Work on its data pages (Data and access, a kind of data, its entries). Ask $owner to change apps' access themselves.")
        }
    }

    private const val TITLE_BOTTOM_PX = 700
    private const val FIRST_PAGE = "health connect"
    private val FIRST_PAGE_ALLOWED = listOf("data and access")

    private val BLOCKED_TITLES = setOf(
        "app permissions", "app access", "permissions", "manage data", "data sources and priority",
        "backup and restore", "auto-delete", "connected apps", "remove access",
    )
    private val BLOCKED_WORDS = listOf(
        "allow all", "allowed to read", "allowed to write", "not allowed access", "allowed access",
        "remove access", "delete all data", "auto-delete", "access past data", "access data in the background",
    )

    private val BLOCKED_IDS = setOf("menu_data_sources")

    private val BLOCKED_ELEMENTS = listOf(
        "app permissions", "manage data", "remove access", "see app permissions",
        "data sources and priority", "app access", "auto-delete", "backup and restore", "connected apps",
    )

    fun findRefusal(nodes: List<Node>, targetWords: List<String>?, languages: List<String>, isTap: Boolean = true, targetIds: List<String> = emptyList()): Refusal? {
        if (languages.isEmpty() || languages.any { it != "en" }) {
            return Refusal.NotEnglish
        }
        if (isTap && targetWords == null) return Refusal.Guarded("Receptor couldn't read what is at that point in Health Connect")
        if (targetIds.any { it in BLOCKED_IDS }) return Refusal.Guarded("That button in Health Connect leads to apps' access")
        val words = targetWords.orEmpty()
        words.firstOrNull { it.startsWith("delete all") }?.let {
            return Refusal.Guarded("\"$it\" in Health Connect deletes more than single entries")
        }

        val title = nodes.filter { it.topPx < TITLE_BOTTOM_PX && it.text.isNotEmpty() && it.text != "navigate up" && it.text != "more options" }
            .minByOrNull { it.topPx }?.text

        val texts = nodes.map { it.text }.toSet()
        val firstPage = title == FIRST_PAGE ||
            ("data and access" in texts && ("app permissions" in texts || "manage data" in texts))
        if (firstPage && isTap) {
            return if (words.any { w -> FIRST_PAGE_ALLOWED.any { w == it || w.startsWith("$it ") } }) null
            else Refusal.Guarded("On Health Connect's first page agents can only open Data and access")
        }
        if (title != null && title in BLOCKED_TITLES) return Refusal.Guarded("This Health Connect screen ($title) gives or takes away apps' access")
        BLOCKED_WORDS.firstOrNull { w -> nodes.any { it.text == w || it.text.startsWith("$w ") } }?.let {
            return Refusal.Guarded("This Health Connect screen gives or takes away apps' access (\"$it\")")
        }
        if (nodes.any { it.isSwitch }) return Refusal.Guarded("This Health Connect screen has switches for apps' access")
        BLOCKED_ELEMENTS.firstOrNull { b -> words.any { it == b || it.startsWith(b) } }?.let {
            return Refusal.Guarded("\"$it\" in Health Connect leads to apps' access")
        }
        return null
    }
}
