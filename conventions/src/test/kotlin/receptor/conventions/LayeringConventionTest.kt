package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LayeringConventionTest {
    private val minimumMainFiles = mapOf("core" to 15, "shell" to 5, "server" to 6, "broker" to 65, "runtime" to 8, "androidkit" to 2, "uikit" to 15, "shellkit" to 3, "sandbox" to 6, "modules:screen" to 6, "modules:pin" to 7, "modules:sms" to 6, "modules:places" to 6, "modules:shared" to 2)
    private val otherAndroidLayers = listOf(
        "receptor.server.", "receptor.shell.", "io.ktor.", "app.receptor.runtime.", "app.receptor.broker.",
        "app.receptor.sandbox.", "app.receptor.androidkit.", "app.receptor.shellkit.", "app.receptor.uikit.",
    )
    private val allowedProjectEdges = mapOf(
        "core" to emptySet(), "shell" to setOf("core"), "server" to setOf("shell", "core"), "broker" to setOf("server", "core", "androidkit", "uikit"), "runtime" to setOf("server"),
        "androidkit" to setOf("shell"), "uikit" to setOf("core"), "shellkit" to setOf("shell", "androidkit"), "sandbox" to setOf("shellkit"), "modules:screen" to setOf("core", "uikit"), "modules:pin" to setOf("core", "uikit"), "modules:sms" to setOf("core", "uikit"), "modules:places" to setOf("core", "uikit"),
    )
    private val forbiddenImportPrefixes = mapOf(
        "broker" to listOf("app.receptor.runtime.", "app.receptor.shellkit.", "app.receptor.sandbox.", "app.receptor.module.screen.", "app.receptor.module.pin.", "app.receptor.module.sms.", "app.receptor.module.places."),
        "runtime" to listOf("app.receptor.broker.", "app.receptor.sandbox.", "app.receptor.androidkit.", "app.receptor.shellkit.", "app.receptor.uikit."),
        "sandbox" to listOf("receptor.server.", "io.ktor.", "app.receptor.runtime.", "app.receptor.broker.", "app.receptor.uikit."),
        "shellkit" to listOf("receptor.server.", "io.ktor.", "app.receptor.runtime.", "app.receptor.broker.", "app.receptor.sandbox.", "app.receptor.uikit."),
        "androidkit" to listOf("receptor.server.", "io.ktor.", "app.receptor.runtime.", "app.receptor.broker.", "app.receptor.sandbox.", "app.receptor.shellkit.", "app.receptor.uikit."),
        "uikit" to otherAndroidLayers - "app.receptor.uikit." + "app.receptor.module.",
        "modules:screen" to otherAndroidLayers - "app.receptor.uikit." + listOf("app.receptor.module.pin.", "app.receptor.module.sms.", "app.receptor.module.places."),
        "modules:pin" to otherAndroidLayers - "app.receptor.uikit." + listOf("app.receptor.module.screen.", "app.receptor.module.sms.", "app.receptor.module.places."),
        "modules:sms" to otherAndroidLayers - "app.receptor.uikit." + listOf("app.receptor.module.screen.", "app.receptor.module.pin.", "app.receptor.module.places."),
        "modules:places" to otherAndroidLayers - "app.receptor.uikit." + listOf("app.receptor.module.screen.", "app.receptor.module.pin.", "app.receptor.module.sms."),
        "modules:shared" to otherAndroidLayers + listOf("app.receptor.module.screen.", "app.receptor.module.pin.", "app.receptor.module.sms.", "app.receptor.module.places."),
    )

    private val jvmModules = setOf("core", "shell", "server")
    private val projects = ModuleFolder.entries.filter { it.androidProjectPath != null }
    private val settings = tree.toGradleRootFile("settings.gradle.kts").readText()

    private fun assertRegisteredProjects(source: String) {
        val include = Regex("""\binclude\s*\(([^)]*)\)""")
        val paths = include.findAll(KotlinComments.codeOnly(source)).flatMap { call ->
            val arguments = source.substring(requireNotNull(call.groups[1]).range)
            arguments.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { it.removeSurrounding("\"") }
        }.toSet()
        assertEquals(projects.mapNotNull { it.androidProjectPath }.toSet(), paths)
    }

    @Test fun `Android settings include exactly the registered Gradle projects`() {
        assertRegisteredProjects(settings)
    }

    @Test fun `an unregistered Gradle project fails the registry check`() {
        assertFailsWith<AssertionError> { assertRegisteredProjects(settings + "\ninclude(\":foo\")") }
    }

    @Test fun `every Android Kotlin source folder has layer rules`() {
        val sources = SourceTree.KOTLIN_MODULES.toSet() - ModuleFolder.CONVENTIONS.moduleName
        assertEquals(sources, minimumMainFiles.keys)
        assertEquals(sources, forbiddenImportPrefixes.keys + jvmModules)
        assertEquals(projects.map { it.moduleName }.toSet(), allowedProjectEdges.keys)
    }

    private val importLine = Regex("""^import\s+([\w.]+)""", RegexOption.MULTILINE)

    private fun mainFiles(module: String) =
        tree.kotlinFiles(module).filter { "/src/main/" in it.path }.also { requireFound("main files in $module", it.size, minimumMainFiles.getValue(module)) }

    private fun importsIn(module: String) =
        mainFiles(module).flatMap { file -> importLine.findAll(file.text).map { file.path to it.groupValues[1] } }

    private fun codeReferences(module: String, prefixes: List<String>): List<Pair<String, String>> {
        val reference = Regex("""(?<![\w.])(${prefixes.joinToString("|") { Regex.escape(it) }})[\w.]+""")
        return mainFiles(module).flatMap { file -> reference.findAll(KotlinComments.codeOnly(file.text)).map { file.path to it.value } }
    }

    @Test fun `core, shell and server never use Android`() {
        val android = listOf("android.", "androidx.")
        assertEquals(emptyList(), jvmModules.flatMap { codeReferences(it, android) })
    }

    @Test fun `core never uses the HTTP server or client`() {
        assertEquals(emptyList(), codeReferences("core", listOf("io.ktor.", "receptor.server.")))
    }

    @Test fun `shell never uses the HTTP server or client`() {
        assertEquals(emptyList(), codeReferences("shell", listOf("io.ktor.", "receptor.server.")))
    }

    @Test fun `no app imports another app, and no Android module imports a layer the table keeps from it`() {
        val violations = forbiddenImportPrefixes.flatMap { (module, forbidden) ->
            importsIn(module).filter { (_, name) -> forbidden.any(name::startsWith) }
        }
        assertEquals(emptyList(), violations)
    }

    @Test fun `Gradle project dependencies follow the layer table`() {
        val edge = Regex("""project\(\s*":([\w:-]+)"\s*\)""")
        val found = allowedProjectEdges.keys.associateWith { module ->
            edge.findAll(tree.getModuleFolder(module).resolve("build.gradle.kts").readText()).map { it.groupValues[1] }.toSet()
        }
        assertEquals(allowedProjectEdges, found)
    }
}
