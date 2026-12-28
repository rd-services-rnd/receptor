package receptor.core.policy

enum class InternetAccess(val key: String) {
    OFF("off"),
    ALLOWED_SITES("allowed_sites"),
    ANY_SITE("any_site"),
    ;

    fun isNarrowerOrEqual(other: InternetAccess): Boolean = ordinal <= other.ordinal

    fun isLowerThan(other: InternetAccess): Boolean = ordinal < other.ordinal

    companion object {
        const val STATUS_KEY = "internet"

        fun find(key: String?): InternetAccess? = entries.firstOrNull { it.key == key }

        fun toNarrower(a: InternetAccess, b: InternetAccess): InternetAccess = if (a.isNarrowerOrEqual(b)) a else b
    }
}
