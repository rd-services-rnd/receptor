package receptor.conventions

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class LocalBannedWordsTest {
    private fun matches(words: LocalBannedWords, line: String) = words.matches(KotlinComments.parse(line).single())

    @Test fun `each line is a case-insensitive pattern`() {
        val words = LocalBannedWords.parse("zebedee\n\n  \\bhost-\\d+\\b  \n")
        assertEquals(true, matches(words, "// Zebedee wants this"))
        assertEquals(true, matches(words, "// runs on host-7"))
        assertEquals(false, matches(words, "// runs on a host"))
    }

    @Test fun `matching lines are numbered from one`() {
        val words = LocalBannedWords.parse("zebedee\n")
        assertEquals(listOf(2, 4), words.listMatchingLines("a\nZebedee here\nb\nsee zebedee\n"))
        assertEquals(emptyList(), LocalBannedWords(emptyList()).listMatchingLines("zebedee"))
    }

    @Test fun `a missing file bans nothing`() {
        val root = Files.createTempDirectory("conventions").toFile()
        try {
            assertEquals(false, matches(LocalBannedWords.read(root), "// Zebedee wants this"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun `the file is read from the conventions folder`() {
        val root = Files.createTempDirectory("conventions").toFile()
        try {
            root.resolve(LocalBannedWords.PATH).apply { parentFile.mkdirs() }.writeText("zebedee\n")
            assertEquals(true, matches(LocalBannedWords.read(root), "// Zebedee wants this"))
        } finally {
            root.deleteRecursively()
        }
    }
}
