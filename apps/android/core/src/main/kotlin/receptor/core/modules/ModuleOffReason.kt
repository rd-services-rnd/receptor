package receptor.core.modules

enum class ModuleOffReason(val key: String) {
    REMOVED("removed"),
    REINSTALLED("reinstalled"),
    NOT_OFFERED("not-offered"),
    MORE_ANDROID_ACCESS("more-android-access"),
    MISSING_REQUIREMENT("missing-requirement"),
    ;

    companion object {
        private const val SEPARATOR = " · "

        fun toDetail(packageName: String, reason: ModuleOffReason): String = "$packageName$SEPARATOR${reason.key}"

        fun find(detail: String): ModuleOffReason? =
            entries.firstOrNull { it.key == detail.substringAfter(SEPARATOR, "") }

        fun findPackage(detail: String): String = detail.substringBefore(SEPARATOR)
    }
}
