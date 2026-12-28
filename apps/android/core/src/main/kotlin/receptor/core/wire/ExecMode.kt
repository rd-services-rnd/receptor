package receptor.core.wire

enum class ExecMode(val key: String) {
    SHELL("shell"),
    RECEPTOR("receptor"),
    ;

    companion object {
        const val KEY = "exec_mode"

        fun find(key: String?): ExecMode? = entries.firstOrNull { it.key == key }
    }
}
