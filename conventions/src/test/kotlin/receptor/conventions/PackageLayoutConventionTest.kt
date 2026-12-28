package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertTrue

class PackageLayoutConventionTest {
    private val mainSources: List<SourceFile> by lazy {
        val kotlin = SourceTree.KOTLIN_MODULES.flatMap(tree::kotlinFiles).filter { "/src/main/" in it.path }
        val go = tree.filesOf(SourceTree.GO_MODULE)
        val typescript = tree.filesOf(SourceTree.TYPESCRIPT_MODULE).filter { "/src/" in it.path }
        kotlin + go + typescript
    }

    @Test fun `no package holds more files than the cap`() {
        requireFound("main source files", mainSources.size, 500)
        val problems = PackageLayout.listCrowded(mainSources).map {
            "${it.folder} holds ${it.fileCount} files, over ${PackageLayout.MAX_FILES_PER_PACKAGE}: split it by owner concept"
        }
        assertTrue(problems.isEmpty(), problems.joinToString("\n"))
    }

    @Test fun `the broker root package holds only manifest entry points and the app's wiring`() {
        val broker = tree.getModuleFolder(ModuleFolder.BROKER.moduleName)
        val packageName = PackageLayout.parseNamespace(broker.resolve("build.gradle.kts").readText())
        val entryPoints = PackageLayout.parseEntryPoints(broker.resolve("src/main/AndroidManifest.xml").readText(), packageName)
        requireFound("broker manifest entry points", entryPoints.components.size, 10)
        val rootFolder = broker.resolve("src/main/kotlin/${packageName.replace('.', '/')}")
        val rootFiles = rootFolder.listFiles().orEmpty().filter { it.isFile && it.extension == "kt" }.map(tree::read)
        requireFound("broker root files", rootFiles.size, entryPoints.components.size)
        val strays = PackageLayout.listStrayAndroidRootFiles(rootFiles, entryPoints.allowedRootNames)
        assertTrue(strays.isEmpty(), strays.joinToString("\n") { "$it is neither a manifest entry point nor wiring: move it to its owner concept's package" })
    }

    @Test fun `the relay src root holds only the Worker's main file and its Env`() {
        val relay = tree.getModuleFolder(ModuleFolder.RELAY.moduleName)
        val main = PackageLayout.parseWranglerMain(relay.resolve("wrangler.toml").readText())
        val rootFiles = relay.resolve("src").listFiles().orEmpty().filter { it.isFile && it.extension == "ts" }.map(tree::read)
        requireFound("relay root files", rootFiles.size, 1)
        val strays = PackageLayout.listStrayRelayRootFiles(rootFiles, main)
        assertTrue(strays.isEmpty(), strays.joinToString("\n") { "$it belongs in a domain folder under src/" })
    }
}
