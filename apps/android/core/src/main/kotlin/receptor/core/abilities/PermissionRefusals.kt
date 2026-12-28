package receptor.core.abilities

data class PermissionRefusal(val blocked: Set<String>, val isSilent: Boolean)

object PermissionRefusals {
    fun build(refused: Set<String>, rationaleBefore: Set<String>, rationaleAfter: Set<String>): PermissionRefusal {
        val promptable = refused - AskablePermissions.ACCESS_BACKGROUND_LOCATION
        return PermissionRefusal(
            blocked = refused - rationaleAfter,
            isSilent = promptable.isNotEmpty() && promptable.none { it in rationaleBefore || it in rationaleAfter },
        )
    }

    fun toBlocked(before: Set<String>, refusal: PermissionRefusal, granted: Set<String>): Set<String> =
        (before + refusal.blocked) - granted
}
