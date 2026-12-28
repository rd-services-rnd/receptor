package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals

class RepositoryNameConventionTest {
    private val repository: String = requireNotNull(
        Regex("""^receptor\.repository=(\S+)$""", RegexOption.MULTILINE).find(tree.toGradleRootFile("gradle.properties").readText()),
    ) { "gradle.properties has no receptor.repository" }.groupValues[1]

    @Test fun `only gradle properties names the GitHub repository in code, scripts and config`() {
        val files = SourceTree.KOTLIN_MODULES.flatMap(tree::kotlinFiles) + tree.buildScripts() + tree.shellScripts() + tree.configFiles() +
            tree.filesWithExtension(SourceTree.GO_MODULE, "go") + tree.filesWithExtension(SourceTree.TYPESCRIPT_MODULE, "ts")
        requireFound("code, script and config files", files.size, 500)
        assertEquals(emptyList(), files.filter { repository in it.text }.map { it.path })
    }
}
