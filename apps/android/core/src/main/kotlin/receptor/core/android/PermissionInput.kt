package receptor.core.android

sealed interface PermissionInput {
    data object Finish : PermissionInput
    class Request(val permissions: List<String>) : PermissionInput

    companion object {
        const val EXTRA_PERMISSIONS = "permissions"

        fun parse(permissions: List<String>): PermissionInput = if (permissions.isEmpty()) Finish else Request(permissions)
    }
}
