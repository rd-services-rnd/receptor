package receptor.core.sandbox

enum class CodeRuntimeCall(
    val code: Int,
    val key: String,
) {
    OPEN_EGRESS_LEASE(110, "open_egress_lease"),
    CLOSE_EGRESS_LEASE(111, "close_egress_lease"),
    ;

    companion object {
        const val SERVICE = "app.receptor.runtime.CodeModuleService"
        const val FIRST_CODE = 100
        const val LAST_CODE = 199

        fun find(code: Int): CodeRuntimeCall? = entries.firstOrNull { it.code == code }
    }
}
