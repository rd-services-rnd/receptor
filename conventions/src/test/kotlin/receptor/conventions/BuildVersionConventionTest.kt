package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals

class BuildVersionConventionTest {
    private fun runBuildVersion(repository: String, runNumber: Int): List<String> {
        val process = ProcessBuilder("tools/build-version.sh").directory(tree.root).redirectErrorStream(true)
            .apply { environment().putAll(mapOf("GITHUB_REPOSITORY" to repository, "GITHUB_RUN_NUMBER" to "$runNumber")) }.start()
        val lines = process.inputStream.bufferedReader().readLines()
        assertEquals(0, process.waitFor(), lines.joinToString("\n"))
        return lines
    }

    @Test fun `the public repository's first build is newer than every build made before it opened`() {
        val repository = tree.root.resolve("apps/android/gradle.properties").readLines().first { it.startsWith("receptor.repository=") }.substringAfter("=")
        assertEquals(listOf("build=100001", "version=0.3.100001"), runBuildVersion(repository, 1))
    }

    @Test fun `any other repository uses its run number`() {
        assertEquals(listOf("build=12", "version=0.3.12"), runBuildVersion("example/fork", 12))
    }
}
