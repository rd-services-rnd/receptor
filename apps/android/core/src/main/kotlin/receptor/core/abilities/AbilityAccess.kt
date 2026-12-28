package receptor.core.abilities

enum class AbilityAccess(val key: String) {
    GRANTED("granted"),
    LIMITED("limited"),
    DENIED("denied"),
    UNKNOWN("unknown"),
    ;

    companion object {
        fun build(grants: List<PartGrant>): AbilityAccess = when {
            grants.all { it == PartGrant.GRANTED } -> GRANTED
            grants.any { it == PartGrant.GRANTED } -> LIMITED
            grants.any { it == PartGrant.UNKNOWN } -> UNKNOWN
            else -> DENIED
        }
    }
}
