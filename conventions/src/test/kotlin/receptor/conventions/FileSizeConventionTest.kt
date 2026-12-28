package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FileSizeConventionTest {
    @Test fun `no source file in any checked language exceeds the non-blank line limit`() {
        val files = SourceTree.COMMENT_SCOPES.flatMap { tree.filesOf(it) }
        requireFound("source files", files.size, 200)
        val problems = FileSizeLimit.listOversized(files).map {
            "${it.path} has ${it.nonBlankLineCount} non-blank lines, over ${FileSizeLimit.MAX_NON_BLANK_LINES}: split it along its seams"
        }
        assertTrue(problems.isEmpty(), problems.joinToString("\n"))
    }

    @Test fun `the limit holds for Go, TypeScript and shell files as well as Kotlin`() {
        fun file(path: String, lines: Int) = SourceFile(path, "x\n".repeat(lines))
        val files = listOf("a.kt", "b.go", "c.ts", "d.sh", "e.gradle.kts").flatMap { listOf(file(it, 400), file("over/$it", 401)) }
        assertEquals(listOf("over/a.kt", "over/b.go", "over/c.ts", "over/d.sh", "over/e.gradle.kts"), FileSizeLimit.listOversized(files).map { it.path })
    }
}
