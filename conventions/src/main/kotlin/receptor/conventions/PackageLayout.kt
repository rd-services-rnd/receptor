package receptor.conventions

object PackageLayout {
    const val MAX_FILES_PER_PACKAGE = 40
    private const val LOG_SUFFIX = "Log"
    private const val APP_SUFFIX = "App"
    private val component = Regex("<(application|activity|service|receiver|provider)\\b[^>]*?\\bandroid:name=\"([^\"]+)\"")
    private val namespace = Regex("namespace\\s*=\\s*\"([^\"]+)\"")
    private val wranglerMain = Regex("(?m)^main\\s*=\\s*\"([^\"]+)\"")
    private val workerEnv = Regex("(?m)^export interface Env\\b")

    data class Crowded(val folder: String, val fileCount: Int)

    fun listCrowded(files: List<SourceFile>): List<Crowded> =
        files.groupingBy { it.path.substringBeforeLast('/') }.eachCount()
            .filterValues { it > MAX_FILES_PER_PACKAGE }
            .map { (folder, count) -> Crowded(folder, count) }
            .sortedBy { it.folder }

    fun parseNamespace(buildScript: String): String = requireNotNull(namespace.find(buildScript)) { "No namespace in the build script" }.groupValues[1]

    data class EntryPoints(val application: String?, val components: Set<String>) {
        val allowedRootNames: Set<String> get() = components + listOfNotNull(application, application?.let { it.removeSuffix(APP_SUFFIX) + LOG_SUFFIX })
    }

    fun parseEntryPoints(manifest: String, packageName: String): EntryPoints {
        val named = component.findAll(manifest).map { it.groupValues[1] to toSimpleName(it.groupValues[2], packageName) }
            .filter { it.second != null }.map { it.first to checkNotNull(it.second) }.toList()
        return EntryPoints(named.firstOrNull { it.first == "application" }?.second, named.map { it.second }.toSet())
    }

    private fun toSimpleName(name: String, packageName: String): String? {
        val full = if (name.startsWith(".")) packageName + name else name
        return full.substringAfterLast('.').takeIf { full.substringBeforeLast('.') == packageName }
    }

    fun listStrayAndroidRootFiles(rootFiles: List<SourceFile>, allowedNames: Set<String>): List<String> =
        rootFiles.filter { it.path.substringAfterLast('/').removeSuffix(".kt") !in allowedNames }.map { it.path }

    fun parseWranglerMain(wranglerToml: String): String =
        requireNotNull(wranglerMain.find(wranglerToml)) { "No main in wrangler.toml" }.groupValues[1]

    fun listStrayRelayRootFiles(rootFiles: List<SourceFile>, mainPath: String): List<String> =
        rootFiles.filterNot { it.path.endsWith("/$mainPath") || workerEnv.containsMatchIn(it.text) }.map { it.path }
}
