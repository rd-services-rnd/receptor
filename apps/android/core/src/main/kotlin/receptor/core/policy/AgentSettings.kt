package receptor.core.policy

import receptor.core.cli.Outbound

data class AgentSettings(
    val asksEveryStep: Boolean,
    val canAct: Boolean,
    val canUseAnyApp: Boolean,
    val asking: Set<Outbound>,
    val asksAfterReading: Boolean,
    val code: CodeAccess,
    val internet: InternetAccess,
    val riskyAbilities: Set<RiskyAbilityId>,
) {
    init {
        require(matchesCodeAndInternet(code, internet)) { "code $code does not match internet $internet" }
        require(matchesAskingAndCode(asksEveryStep, code)) { "an agent that asks before every step can't run code" }
    }

    val sendsUnasked: Set<Outbound> get() = if (asksEveryStep || !canAct) emptySet() else Outbound.entries.toSet() - asking

    val sendsUnaskedAfterReading: Boolean get() = sendsUnasked.isNotEmpty() && !asksAfterReading

    fun asks(kind: Outbound): Boolean = kind in asking

    fun isNarrowerOrEqual(other: AgentSettings): Boolean =
        (asksEveryStep || !other.asksEveryStep) &&
            (!canAct || other.canAct) &&
            (!canUseAnyApp || other.canUseAnyApp) &&
            asking.containsAll(other.asking) &&
            (asksAfterReading || !other.asksAfterReading) &&
            code.isNarrowerOrEqual(other.code) &&
            internet.isNarrowerOrEqual(other.internet) &&
            other.riskyAbilities.containsAll(riskyAbilities)

    fun isWiderSomewhereThan(before: AgentSettings): Boolean = !isNarrowerOrEqual(before)

    fun toNoWiderThan(other: AgentSettings): AgentSettings = AgentSettings(
        asksEveryStep = asksEveryStep || other.asksEveryStep,
        canAct = canAct && other.canAct,
        canUseAnyApp = canUseAnyApp && other.canUseAnyApp,
        asking = asking + other.asking,
        asksAfterReading = asksAfterReading || other.asksAfterReading,
        code = CodeAccess.toNarrower(code, other.code),
        internet = InternetAccess.toNarrower(internet, other.internet),
        riskyAbilities = riskyAbilities intersect other.riskyAbilities,
    )

    companion object {
        fun matchesAskingAndCode(asksEveryStep: Boolean, code: CodeAccess): Boolean = !asksEveryStep || !code.runsCode

        fun matchesCodeAndInternet(code: CodeAccess, internet: InternetAccess): Boolean = when (code) {
            CodeAccess.NONE -> internet == InternetAccess.OFF
            CodeAccess.OFFLINE -> internet == InternetAccess.OFF || internet == InternetAccess.ALLOWED_SITES
            CodeAccess.ONLINE -> internet == InternetAccess.ANY_SITE
        }
    }
}
