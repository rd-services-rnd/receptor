package receptor.core.wire

sealed interface SandboxAccess {
    val token: String

    data class Grant(override val token: String) : SandboxAccess
    data class Assignment(override val token: String) : SandboxAccess

    companion object {
        const val SLOT = "slot"
        const val ASSIGNMENT = "assignment"
    }
}
