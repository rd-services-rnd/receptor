package receptor.core.doctor

enum class FindingStatus(val key: String) {
    OK("ok"),
    ATTENTION("attention"),
    PROBLEM("problem"),
    UNKNOWN("unknown"),
}

data class Finding(
    val check: Check,
    val status: FindingStatus,
    val detail: String,
    val advice: String? = null,
    val settings: SettingsScreen? = null,
)
