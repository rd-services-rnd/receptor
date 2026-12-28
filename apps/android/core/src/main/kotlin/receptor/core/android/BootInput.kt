package receptor.core.android

enum class BootInput {
    IGNORE, BOOT, REPLACED;

    companion object {
        fun parse(action: String?, bootCompleted: String, packageReplaced: String): BootInput = when (action) {
            bootCompleted -> BOOT
            packageReplaced -> REPLACED
            else -> IGNORE
        }
    }
}
