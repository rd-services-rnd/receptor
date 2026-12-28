package receptor.core.policy

import kotlin.test.Test
import kotlin.test.assertEquals

class HealthConnectAgreementTest {
    @Test fun everyPageTargetAndLanguageIsRefusedOrAllowedByTheRulesWrittenOutBelow() {
        val texts = listOf("", "navigate up", "more options", "health connect", "data and access", "app permissions",
            "manage data", "entries", "allow all", "allowed to read steps", "delete all data", "connected apps", "unknown")
        val targets = listOf(null, emptyList(), listOf("data and access"), listOf("data and access today"),
            listOf("delete all entries"), listOf("app permissions"), listOf("unknown"), listOf("manage data now"))
        val languages = listOf(emptyList(), listOf("en"), listOf("en", "en"), listOf("en", "fr"), listOf("EN"))
        for (first in texts) for (second in texts) for (top in listOf(-1, 699, 700)) for (switch in listOf(false, true)) {
            val nodes = listOf(ExpectedRules.Node(first, top), ExpectedRules.Node(second, 800, switch))
            val pureNodes = nodes.map { HealthConnectAccess.Node(it.text, it.top, it.isSwitch) }
            for (words in targets) for (language in languages) for (tap in listOf(false, true)) {
                for (ids in listOf(emptyList(), listOf("menu_data_sources"))) {
                    val expected = ExpectedRules.decide(nodes, words, language, tap, ids)
                    val actual = HealthConnectAccess.findRefusal(pureNodes, words, language, tap, ids)?.text
                    assertEquals(expected, actual)
                }
            }
        }
    }

    private object ExpectedRules {
        data class Node(val text: String, val top: Int, val isSwitch: Boolean = false)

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

        fun decide(nodes: List<Node>, targetWords: List<String>?, languages: List<String>, tap: Boolean = true, targetIds: List<String> = emptyList()): String? {
            if (languages.isEmpty() || languages.any { it != "en" }) {
                return "Agents can't act in Health Connect unless the phone is set to English"
            }
            if (tap && targetWords == null) return "Receptor couldn't read what is at that point in Health Connect"
            if (targetIds.any { it in BLOCKED_IDS }) return "That button in Health Connect leads to apps' access"
            val words = targetWords.orEmpty()
            words.firstOrNull { it.startsWith("delete all") }?.let {
                return "\"$it\" in Health Connect deletes more than single entries"
            }

            val title = nodes.filter { it.top < 700 && it.text.isNotEmpty() && it.text != "navigate up" && it.text != "more options" }
                .minByOrNull { it.top }?.text

            val texts = nodes.map { it.text }.toSet()
            val firstPage = title == FIRST_PAGE ||
                ("data and access" in texts && ("app permissions" in texts || "manage data" in texts))
            if (firstPage && tap) {
                return if (words.any { w -> FIRST_PAGE_ALLOWED.any { w == it || w.startsWith("$it ") } }) null
                else "On Health Connect's first page agents can only open Data and access"
            }
            if (title != null && title in BLOCKED_TITLES) return "This Health Connect screen ($title) gives or takes away apps' access"
            BLOCKED_WORDS.firstOrNull { w -> nodes.any { it.text == w || it.text.startsWith("$w ") } }?.let {
                return "This Health Connect screen gives or takes away apps' access (\"$it\")"
            }
            if (nodes.any { it.isSwitch }) return "This Health Connect screen has switches for apps' access"
            BLOCKED_ELEMENTS.firstOrNull { b -> words.any { it == b || it.startsWith(b) } }?.let {
                return "\"$it\" in Health Connect leads to apps' access"
            }
            return null
        }
    }
}
