package receptor.core.abilities

enum class AbilityStatus(val agentWord: String, val isUsable: Boolean = false, val hasAccessLeft: Boolean = false, val canAskForAccess: Boolean = false) {
    NOT_ON_THIS_PHONE("not on this phone"),
    OFF("off"),
    NEEDS_ACCESS("needs access", hasAccessLeft = true, canAskForAccess = true),
    CHECKING_ACCESS("checking access", hasAccessLeft = true),
    PARTLY_ON("partly on", isUsable = true, hasAccessLeft = true, canAskForAccess = true),
    ON("on", isUsable = true),
    ;

    fun canBeSwitched(isOn: Boolean): Boolean = isOn || this != NOT_ON_THIS_PHONE

    companion object {
        fun build(isOnThisPhone: Boolean, isChosen: Boolean, parts: List<GrantPart>): AbilityStatus {
            val required = GrantPart.listRequired(parts).map { it.grant }
            return when {
                !isOnThisPhone -> NOT_ON_THIS_PHONE
                !isChosen -> OFF
                required.all { it == PartGrant.GRANTED } -> ON
                parts.any { it.grant == PartGrant.GRANTED } -> PARTLY_ON
                required.any { it == PartGrant.MISSING } -> NEEDS_ACCESS
                else -> CHECKING_ACCESS
            }
        }
    }
}
