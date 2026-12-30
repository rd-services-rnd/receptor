package receptor.core.policy

import receptor.core.cli.Outbound

private val EVERY_KIND = Outbound.entries.toSet()

enum class AgentMode(val key: String, val label: String, val subtitle: String, val settings: AgentSettings, val subtitleWithoutScreen: String = subtitle) {
    ASK_ME_FIRST(
        "ask_me_first", "Ask me first", "Asks you before every step",
        AgentSettings(asksEveryStep = true, canAct = true, canUseAnyApp = false, asking = EVERY_KIND, asksAfterReading = true, code = CodeAccess.NONE, internet = InternetAccess.OFF, riskyAbilities = emptySet()),
    ),
    READ_ONLY(
        "read_only", "Read only", "Can read shared data, can't make changes",
        AgentSettings(asksEveryStep = false, canAct = false, canUseAnyApp = false, asking = EVERY_KIND, asksAfterReading = true, code = CodeAccess.NONE, internet = InternetAccess.OFF, riskyAbilities = emptySet()),
    ),
    CAREFUL(
        "careful", "Careful", "Uses allowed apps and asks before sending",
        AgentSettings(asksEveryStep = false, canAct = true, canUseAnyApp = false, asking = EVERY_KIND, asksAfterReading = true, code = CodeAccess.NONE, internet = InternetAccess.OFF, riskyAbilities = emptySet()),
        subtitleWithoutScreen = "Can make changes, but asks before sending",
    ),
    TRUSTED(
        "trusted", "Trusted", "Uses any app you haven't hidden and runs code offline",
        AgentSettings(asksEveryStep = false, canAct = true, canUseAnyApp = true, asking = emptySet(), asksAfterReading = true, code = CodeAccess.OFFLINE, internet = InternetAccess.OFF, riskyAbilities = emptySet()),
    ),
    AUTOPILOT(
        "autopilot", "Autopilot", "Acts without asking and runs code on allowed sites",
        AgentSettings(asksEveryStep = false, canAct = true, canUseAnyApp = true, asking = emptySet(), asksAfterReading = false, code = CodeAccess.OFFLINE, internet = InternetAccess.ALLOWED_SITES, riskyAbilities = emptySet()),
    ),
    FULL_ACCESS(
        "full_access", "Full access", "Acts without asking, uses the risky abilities you've turned on and runs code on any site",
        AgentSettings(asksEveryStep = false, canAct = true, canUseAnyApp = true, asking = emptySet(), asksAfterReading = false, code = CodeAccess.ONLINE, internet = InternetAccess.ANY_SITE, riskyAbilities = RiskyAbilityId.entries.toSet()),
    ),
    ;

    companion object {
        val SHOWN_FIRST = listOf(READ_ONLY, CAREFUL)
        val MORE = listOf(ASK_ME_FIRST, TRUSTED, AUTOPILOT, FULL_ACCESS)
        val AT_SIGN_IN = READ_ONLY
        val BRAKE = CAREFUL

        fun find(key: String?): AgentMode? = entries.firstOrNull { it.key == key }

        fun findMatch(settings: AgentSettings): AgentMode? = entries.firstOrNull { it.settings == settings }
    }
}
