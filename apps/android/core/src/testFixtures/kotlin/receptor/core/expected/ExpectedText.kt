package receptor.core.expected

import java.io.File

object ExpectedText {
    fun requireMatch(test: Any, fileName: String, actual: String) {
        requireSame(fileName, test.javaClass.getResource(fileName)?.readText(), actual, "is not beside ${test.javaClass.name} in src/test/resources")
    }

    fun requireMatch(file: File, actual: String) =
        requireSame(file.name, file.takeIf { it.isFile }?.readText(), actual, "is not in ${file.parent}")

    private fun requireSame(fileName: String, expected: String?, actual: String, missing: String) {
        if (expected == actual) return
        val written = File("build/expected-text/$fileName").apply { parentFile.mkdirs(); writeText(actual) }
        val problem = if (expected == null) missing else "differs: ${findFirstDifference(expected, actual)}"
        throw AssertionError("$fileName $problem. The whole new text is in ${written.absolutePath}")
    }

    internal fun findFirstDifference(expected: String, actual: String): String {
        val expectedLines = expected.lines()
        val actualLines = actual.lines()
        val line = (0..maxOf(expectedLines.size, actualLines.size)).first { expectedLines.getOrNull(it) != actualLines.getOrNull(it) }
        return "line ${line + 1} was expected to be <${expectedLines.getOrNull(line)}> but is <${actualLines.getOrNull(line)}>"
    }
}
