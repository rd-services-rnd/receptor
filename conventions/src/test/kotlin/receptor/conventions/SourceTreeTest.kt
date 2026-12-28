package receptor.conventions

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SourceTreeTest {
    private fun withTree(files: List<String>, modulePaths: Map<String, String>, check: (SourceTree) -> Unit) {
        val root = Files.createTempDirectory("source-tree").toFile()
        try {
            files.forEach { root.resolve(it).apply { parentFile.mkdirs() }.writeText("x\n") }
            check(SourceTree(root, modulePaths))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun `a Kotlin file under a module registered at a nested path belongs to that module`() {
        val path = "apps/android/core/src/main/kotlin/A.kt"
        withTree(listOf(path), mapOf("core" to "apps/android/core")) { tree ->
            assertEquals(listOf(path), tree.kotlinFiles("core").map { it.path })
        }
    }

    @Test fun `files of one extension are found under a module registered at a nested path`() {
        withTree(listOf("services/relay/src/a.ts", "services/relay/src/b.js"), mapOf("relay" to "services/relay")) { tree ->
            assertEquals(listOf("services/relay/src/a.ts"), tree.filesWithExtension("relay", "ts").map { it.path })
        }
    }

    @Test fun `shell scripts skip the Swift package manager's local build folder`() {
        withTree(listOf("tools/a.sh", "apps/ios/.build/checkouts/swift-crypto/scripts/b.sh"), emptyMap()) { tree ->
            assertEquals(listOf("tools/a.sh"), tree.shellScripts().map { it.path })
        }
    }

    @Test fun `package manifests are found in every folder except installed packages`() {
        withTree(listOf("site/package.json", "services/relay/package.json", "site/node_modules/a/package.json"), emptyMap()) { tree ->
            assertEquals(listOf("services/relay/package.json", "site/package.json"), tree.packageManifests().map { it.path })
        }
    }

    @Test fun `asking for a module that is not registered fails`() {
        withTree(emptyList(), mapOf("core" to "core")) { tree ->
            val failure = assertFailsWith<IllegalArgumentException> { tree.getModuleFolder("broker") }
            assertEquals("No folder is registered for module broker", failure.message)
        }
    }
}
