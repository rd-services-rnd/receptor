package receptor.core.expected

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CaseTableTest {
    @Test fun casesWithTheSameOutcomeShareALineAndAColumnThatDoesNotMatterIsLeftOut() {
        val table = CaseTable("path", "method")
        for (path in listOf("/", "/x")) for (method in listOf("GET", "PUT")) table.add(if (path == "/" && method == "GET") 200 else 404, path, method)
        assertEquals(
            """
            path: "/" | "/x"
            method: "GET" | "PUT"

            => 200
               path "/"; method "GET"

            => 404
               path "/"; method "PUT"
               path "/x"

            """.trimIndent(),
            table.render(),
        )
    }

    @Test fun mergedCasesCoverExactlyTheCasesAdded() {
        val cases = (0 until 5).flatMap { a -> (0 until 4).flatMap { b -> (0 until 3).map { c -> listOf(a, b, c) } } }
            .filter { (a, b, c) -> (a * 7 + b * 5 + c * 3) % 4 != 0 }
            .map { case -> case.map { setOf(it) } }
        val covered = CaseTable.mergeCases(cases).flatMap { (a, b, c) -> a.flatMap { x -> b.flatMap { y -> c.map { z -> listOf(setOf(x), setOf(y), setOf(z)) } } } }
        assertEquals(cases.size, covered.size)
        assertEquals(cases.toSet(), covered.toSet())
    }

    @Test fun aLongValueIsListedOnceAndNamedByItsNumber() {
        val table = CaseTable("body")
        table.add("read", "short")
        table.add("refused", "x".repeat(40))
        assertEquals("body: \"short\"\n   #1 \"${"x".repeat(40)}\"\n\n=> read\n   body \"short\"\n\n=> refused\n   body #1\n", table.render())
    }

    @Test fun aNewlineAndABackslashFollowedByAnNAreShownApart() {
        val table = CaseTable("text")
        listOf("a\nb", "a\\nb").forEach { table.add(it.length, it) }
        assertEquals("text: \"a\\nb\" | \"a\\\\nb\"\n\n=> 3\n   text \"a\\nb\"\n\n=> 4\n   text \"a\\\\nb\"\n", table.render())
    }

    @Test fun aCaseMustNameEveryColumn() {
        assertFailsWith<IllegalArgumentException> { CaseTable("path", "method").add(200, "/") }
    }

    @Test fun aDifferenceNamesItsFirstLine() {
        assertEquals("line 2 was expected to be <b> but is <c>", ExpectedText.findFirstDifference("a\nb", "a\nc"))
        assertEquals("line 2 was expected to be <null> but is <b>", ExpectedText.findFirstDifference("a", "a\nb"))
    }
}
