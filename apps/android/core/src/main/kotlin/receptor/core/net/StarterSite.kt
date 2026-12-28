package receptor.core.net

import receptor.core.policy.InternetAccess

enum class StarterSite(vararg hosts: String) {
    WIKIPEDIA("en.wikipedia.org"),
    WEATHER_FORECASTS("api.open-meteo.com"),
    GITHUB_API("api.github.com"),
    PYTHON_PACKAGES("pypi.org", "files.pythonhosted.org"),
    NPM_PACKAGES("registry.npmjs.org"),
    ;

    val patterns: List<SitePattern> = hosts.map(::parseStarterSiteHost)

    fun toState(allowed: List<SitePattern>, blocked: List<SitePattern>): StarterSiteState = when {
        patterns.any { host -> blocked.any { it.overlaps(host) } } -> StarterSiteState.BLOCKED
        patterns.all { SiteListEntry.has(allowed, it) } -> StarterSiteState.ALLOWED
        else -> StarterSiteState.AVAILABLE
    }

    companion object {
        fun hasAvailable(allowed: List<SitePattern>, blocked: List<SitePattern>): Boolean =
            entries.any { it.toState(allowed, blocked) == StarterSiteState.AVAILABLE }

        fun shouldOffer(internet: InternetAccess, allowed: List<SitePattern>, blocked: List<SitePattern>): Boolean =
            internet == InternetAccess.ALLOWED_SITES && allowed.isEmpty() && hasAvailable(allowed, blocked)
    }
}

internal fun parseStarterSiteHost(host: String): SitePattern {
    val pattern = when (val parsed = SitePattern.parse(host)) {
        is SitePatternResult.Valid -> parsed.pattern
        is SitePatternResult.Invalid -> throw IllegalArgumentException("Invalid starter site: $host (${parsed.error})")
    }
    require(!pattern.isWildcard) { "Starter site must not be a wildcard: $host" }
    require(!pattern.isIpLiteral) { "Starter site must not be an IP literal: $host" }
    require(!pattern.isLocalOrTailnetName) { "Starter site must not be a local or tailnet name: $host" }
    require(!pattern.isSharedHostingDomain) { "Starter site must not be a shared hosting domain: $host" }
    require(pattern.port == null) { "Starter site must not fix a non-default port: $host" }
    return pattern
}
