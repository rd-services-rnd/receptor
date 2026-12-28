package receptor.core.sandbox

enum class SandboxSlot(val key: String, val hasInternet: Boolean) {
    OFFLINE1("offline1", hasInternet = false),
    OFFLINE2("offline2", hasInternet = false),
    OFFLINE3("offline3", hasInternet = false),
    OFFLINE4("offline4", hasInternet = false),
    ONLINE1("online1", hasInternet = true),
    ONLINE2("online2", hasInternet = true),
    ONLINE3("online3", hasInternet = true),
    ONLINE4("online4", hasInternet = true),
    ;

    val packageName: String get() = PACKAGE_PREFIX + key
    val socketName: String get() = packageName

    companion object {
        const val PACKAGE_PREFIX = "app.receptor.sandbox."

        val packageNames: Set<String> get() = entries.mapTo(LinkedHashSet()) { it.packageName }

        fun findByKey(key: String): SandboxSlot? = entries.firstOrNull { it.key == key }

        fun findByPackage(packageName: String): SandboxSlot? = entries.firstOrNull { it.packageName == packageName }
    }
}
