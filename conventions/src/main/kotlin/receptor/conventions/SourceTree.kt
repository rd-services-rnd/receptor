package receptor.conventions

import java.io.File

data class SourceFile(val path: String, val text: String) {
    val nonBlankLineCount: Int get() = text.lines().count { it.isNotBlank() }
}

class SourceTree(val root: File, private val modulePaths: Map<String, String> = ModuleFolder.DEFAULT_PATHS) {
    fun getModuleFolder(module: String): File =
        root.resolve(requireNotNull(modulePaths[module]) { "No folder is registered for module $module" })

    fun toGradleRootFile(path: String): File = root.resolve(ModuleFolder.GRADLE_ROOT).resolve(path)

    fun kotlinFiles(module: String): List<SourceFile> {
        val dir = getModuleFolder(module).resolve("src")
        require(dir.isDirectory) { "No source folder for module $module at $dir" }
        return dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.map(::read).sortedBy { it.path }.toList()
    }

    fun buildScripts(): List<SourceFile> =
        root.walkTopDown()
            .onEnter(::isWalked)
            .filter { it.isFile && it.name.endsWith(".gradle.kts") }
            .map(::read)
            .sortedBy { it.path }
            .toList()

    fun filesWithExtension(module: String, extension: String): List<SourceFile> {
        val dir = getModuleFolder(module)
        require(dir.isDirectory) { "No folder for module $module at $dir" }
        return dir.walkTopDown().onEnter(::isWalked)
            .filter { it.isFile && it.extension == extension }.map(::read).sortedBy { it.path }.toList()
    }

    fun shellScripts(): List<SourceFile> =
        root.walkTopDown()
            .onEnter(::isWalked)
            .filter { it.isFile && it.extension == "sh" }
            .map(::read)
            .sortedBy { it.path }
            .toList()

    fun packageManifests(): List<SourceFile> =
        root.walkTopDown()
            .onEnter(::isWalked)
            .filter { it.isFile && it.name == "package.json" }
            .map(::read)
            .sortedBy { it.path }
            .toList()

    fun configFiles(): List<SourceFile> =
        root.walkTopDown()
            .onEnter(::isWalked)
            .filter { it.isFile && isConfigFile(it.relativeTo(root).invariantSeparatorsPath) }
            .map(::read)
            .sortedBy { it.path }
            .toList()

    private fun isConfigFile(path: String): Boolean =
        (path.startsWith(".github/workflows/") && path.endsWith(".yml")) ||
            path.endsWith("/proguard-rules.pro") ||
            (path.endsWith(".xml") && "/src/" in path && (path.endsWith("/AndroidManifest.xml") || "/res/" in path))

    fun publishedTextFiles(): List<SourceFile> =
        root.walkTopDown()
            .onEnter(::isWalked)
            .filter { it.isFile && isPublishedText(it.relativeTo(root).invariantSeparatorsPath) }
            .map(::read)
            .sortedBy { it.path }
            .toList()

    private fun isPublishedText(path: String): Boolean {
        val name = path.substringAfterLast('/')
        val extension = name.substringAfterLast('.', "")
        if (name in LOCAL_ONLY_FILES || path.startsWith(SCREENSHOTS) || path.startsWith("site/dist/")) return false
        if (path.startsWith("docs/") || path.startsWith("site/src/")) return extension.lowercase() !in BINARY_EXTENSIONS
        return extension == "md" ||
            path.startsWith(".github/workflows/") ||
            extension in CONFIG_EXTENSIONS
    }

    private fun isWalked(dir: File) = dir.name !in SKIPPED_FOLDERS && dir.relativeTo(root).invariantSeparatorsPath !in ModuleFolder.NATIVE_BUILD_OUTPUT

    fun filesOf(module: String): List<SourceFile> = when (module) {
        CONFIG_FILES -> configFiles()
        BUILD_SCRIPTS -> buildScripts()
        SHELL_SCRIPTS -> shellScripts()
        GO_MODULE -> filesWithExtension(module, "go")
        TYPESCRIPT_MODULE -> filesWithExtension(module, "ts")
        PUBLISHED_TEXT -> publishedTextFiles()
        else -> kotlinFiles(module)
    }

    fun read(file: File) = SourceFile(
        path = file.relativeTo(root).invariantSeparatorsPath,
        text = file.readText(),
    )

    companion object {
        const val BUILD_SCRIPTS = "build-scripts"
        val KOTLIN_MODULES = ModuleFolder.entries.filter { it.isKotlin }.map { it.moduleName }
        const val SHELL_SCRIPTS = "shell-scripts"
        const val CONFIG_FILES = "config-files"
        const val PUBLISHED_TEXT = "published-text"
        val GO_MODULE = ModuleFolder.CLI.moduleName
        val TYPESCRIPT_MODULE = ModuleFolder.RELAY.moduleName
        val COMMENT_SCOPES = KOTLIN_MODULES + BUILD_SCRIPTS + GO_MODULE + TYPESCRIPT_MODULE + SHELL_SCRIPTS
        private val SKIPPED_FOLDERS = setOf("build", ".build", ".gradle", ".git", "node_modules", ".kotlin", ".wrangler", ".idea")
        private const val SCREENSHOTS = "docs/ux/shots/"
        private val BINARY_EXTENSIONS = setOf(
            "png", "webp", "jpg", "jpeg", "gif", "ico", "mp4", "webm", "woff", "woff2", "pdf", "apk", "zip",
        )
        private val CONFIG_EXTENSIONS = setOf("toml", "properties", "json", "yml", "yaml")
        private val LOCAL_ONLY_FILES = setOf("local.properties", "settings.local.json", ".dev.vars", LocalBannedWords.FILE_NAME)

        fun fromSystemProperty(): SourceTree =
            SourceTree(File(requireNotNull(System.getProperty("receptor.root")) { "Run through Gradle: receptor.root is unset" }))
    }
}
