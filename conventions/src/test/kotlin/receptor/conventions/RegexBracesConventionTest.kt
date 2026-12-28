package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RegexBracesConventionTest {
    @Test fun `every Kotlin regex literal escapes braces that are not quantifiers`() {
        val files = (SourceTree.KOTLIN_MODULES + SourceTree.BUILD_SCRIPTS).flatMap(tree::filesOf)
        requireFound("Kotlin files", files.size, 200)
        val literalCount = files.sumOf { KotlinRegexLiterals.extract(it.text).size }
        requireFound("regex literals", literalCount, 30)
        val violations = RegexBraces.listViolations(files).map(RegexBraceViolation::format)
        assertTrue(violations.isEmpty(), violations.joinToString("\n"))
    }

    @Test fun `unescaped non-quantifier braces fail in Regex, toRegex and Pattern compile literals`() {
        val source = """
            val a = Regex("^\\{([a-z]+)(\\?)?}$")
            val b = Regex(""{foo}"")
            val c = "{bar}".toRegex()
            val d = Regex("a{,3}")
            val e = Regex("a{}")
            val f = Regex("a{1,2,3}")
            val g = Regex("\\\\{escapedBackslash}")
            val h = Regex(pattern = "x}y")
            val i = Regex("a" + "{b}")
            val j = Pattern.compile("{baz}")
            val k = ""{qux}"".trimIndent().toRegex()
        """.trimIndent().replace("\"\"", "\"\"\"")
        val found = RegexBraces.listViolationsInFile(SourceFile("sample.kt", source))
        assertEquals(
            listOf(
                1 to '}',
                2 to '{', 2 to '}',
                3 to '{', 3 to '}',
                4 to '{', 4 to '}',
                5 to '{', 5 to '}',
                6 to '{', 6 to '}',
                7 to '{', 7 to '}',
                8 to '}',
                9 to '{', 9 to '}',
                10 to '{', 10 to '}',
                11 to '{', 11 to '}',
            ),
            found.map { it.line to it.brace },
        )
    }

    @Test fun `escaped braces, quantifiers, character classes, property escapes and literal mode pass`() {
        val source = """
            val a = Regex("^\\{([a-z]+)(\\?)?\\}$")
            val b = Regex("a{2}b{3,}c{4,5}d{1,2}?e{1,2}+")
            val c = Regex("^[0-9a-f]{${'$'}LEN}$")
            val d = Regex("^${'$'}{prefix}\\.[0-9a-f]{32}$")
            val e = Regex("[^}]")
            val f = Regex("[\\w{}\\[\\], ]")
            val g = Regex("[^\\p{L}\\p{N}]+")
            val h = Regex("\\p{L}+\\P{N}+\\x{1F600}\\N{SPACE}")
            val i = Regex("\\Q{literal}\\E")
            val j = Regex("{literal}", RegexOption.LITERAL)
            val k = "{literal}".toRegex(RegexOption.LITERAL)
            val l = Regex(Regex.escape("{literal}"))
            val m = "Regex(\"{not a call}\")"
            val n = "[]}]".toRegex()
            val o = Pattern.compile("{literal}", Pattern.LITERAL)
            val p = "{literal}".trimMargin().toRegex(RegexOption.LITERAL)
            val q = Regex.escape("{literal}").toRegex()
        """.trimIndent()
        assertEquals(emptyList(), RegexBraces.listViolationsInFile(SourceFile("sample.kt", source)))
    }
}
