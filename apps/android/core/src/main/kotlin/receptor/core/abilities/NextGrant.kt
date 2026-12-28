package receptor.core.abilities

sealed interface NextGrant {
    data class Ask(val step: GrantStep) : NextGrant
    data class Offer(val step: GrantStep) : NextGrant
    data object Check : NextGrant
    data object Complete : NextGrant

    fun findStepForSwitch(): GrantStep? = when (this) {
        is Ask -> step
        is Offer -> step.takeIf { it.kind == GrantKind.RUNTIME_PERMISSIONS }
        Check, Complete -> null
    }
}
