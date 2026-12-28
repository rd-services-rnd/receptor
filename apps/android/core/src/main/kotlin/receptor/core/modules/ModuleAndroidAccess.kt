package receptor.core.modules

data class ModuleAndroidAccess(
    val permissions: List<String> = emptyList(),
    val hasInternet: Boolean = false,
) {
    companion object {
        val NONE = ModuleAndroidAccess()
    }
}

object AndroidPermissionName {
    const val MAX_CHARS = 255
    const val MAX_COUNT = 256
    const val ANDROID_PREFIX = "android.permission."
    private val pattern = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

    data class Selection(val valid: List<String>, val skippedCount: Int, val isOverLimit: Boolean)

    fun isValid(value: String): Boolean = value.length <= MAX_CHARS && pattern.matches(value)

    fun select(requested: List<String>): Selection {
        val distinct = requested.distinct()
        val valid = distinct.filter(::isValid).sorted()
        val kept = valid.take(MAX_COUNT)
        return Selection(kept, distinct.size - kept.size, isOverLimit = distinct.size > MAX_COUNT)
    }

    fun listAndroidFirst(permissions: Collection<String>): List<String> =
        permissions.sortedWith(compareByDescending<String> { it.startsWith(ANDROID_PREFIX) }.thenBy { it })
}
