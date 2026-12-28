package receptor.core.modules

object ModulePackageName {
    private const val MAX_CHARS = 255
    private val pattern = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)*")

    fun isValid(value: String): Boolean = value.length <= MAX_CHARS && pattern.matches(value)
}
