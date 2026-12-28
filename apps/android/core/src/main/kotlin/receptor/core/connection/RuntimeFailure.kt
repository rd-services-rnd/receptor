package receptor.core.connection

data class RuntimeFailure(val fault: RuntimeFault, val detail: String) {
    val isClearedByReport: Boolean get() = fault != RuntimeFault.SERVER_START_FAILED
}

enum class RuntimeFault(val notice: RuntimeNotice) {
    SERVER_START_FAILED(RuntimeNotice.COULDNT_START),
    BACKGROUND_TASK_FAILED(RuntimeNotice.PROBLEM),
    BROKER_UNREACHABLE(RuntimeNotice.RECEPTOR_UNREACHABLE),
}

enum class RuntimeNotice {
    COULDNT_START,
    PROBLEM,
    RECEPTOR_UNREACHABLE,
    ;

    companion object {
        fun find(failure: RuntimeFailure?): RuntimeNotice? = failure?.fault?.notice
    }
}
