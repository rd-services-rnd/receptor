package receptor.conventions

object ExactVersion {
    private val EXACT = Regex("""^\d+\.\d+\.\d+(\.\d+)*(-(?!SNAPSHOT)[\w.]+)?$""")
    private val INLINE_COORDINATE = Regex("""["'][\w.-]+:[\w.-]+:([^"']+)["']""")
    private val PLUGIN_VERSION = Regex("""\b(id|kotlin)\s*\([^)]*\)\s*version\s*["(]""")
    private val CATALOGUE_ENTRY = Regex("""^\s*[\w-]+\s*=\s*"([^"]+)"\s*$""")

    fun isExact(version: String): Boolean = EXACT.matches(version)

    fun listLooseCatalogueLines(versionsSection: String): List<String> = versionsSection.lines()
        .map(String::trim)
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .filterNot { line -> CATALOGUE_ENTRY.find(line)?.let { isExact(it.groupValues[1]) } ?: false }

    fun listInlineBuildScriptVersions(script: String): List<String> =
        (INLINE_COORDINATE.findAll(script) + PLUGIN_VERSION.findAll(script)).map { it.value }.toList()
}
