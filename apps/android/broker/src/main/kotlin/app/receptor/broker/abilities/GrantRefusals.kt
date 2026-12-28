package app.receptor.broker.abilities

import receptor.core.abilities.PermissionRefusal
import receptor.core.abilities.PermissionRefusals

class GrantRefusals {
    @Volatile
    var blocked: Set<String> = emptySet()
        private set

    fun record(refusal: PermissionRefusal, granted: Set<String>) {
        blocked = PermissionRefusals.toBlocked(blocked, refusal, granted)
    }
}
