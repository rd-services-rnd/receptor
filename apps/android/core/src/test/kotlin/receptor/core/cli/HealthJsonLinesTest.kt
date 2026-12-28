package receptor.core.cli

import receptor.core.Exit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class HealthJsonLinesTest {
    private fun parse(bytes: ByteArray) = receptor.core.cli.health.HealthWriteInput.parseJsonLines(bytes)

    @Test fun keepsPrimitiveTextNullNestedValuesAndDuplicateKeys() {
        val rows = parse("""

            {"id":" first ","kg":82.5,"time":null,"title":true,"notes":{"x":1},"kind":[1]}
            {"id":"old","id":"new","kg":"83"}

        """.trimIndent().toByteArray())
        assertEquals(listOf(
            mapOf("id" to " first ", "kg" to "82.5", "time" to "null", "title" to "true"),
            mapOf("id" to "new", "kg" to "83"),
        ), rows)
    }

    @Test fun lineErrorsCountNonblankLinesAndPrecedeTheBatchLimit() {
        for (line in listOf("{", "[]", "null", "true", "1", "\"text\"")) {
            val e = assertFailsWith<CommandFailure> { parse(("\n {}\n \n" + line).toByteArray()) }
            assertEquals(Exit.USAGE, e.code)
            assertEquals("line 2 isn't a JSON object", e.message)
        }
        val e = assertFailsWith<CommandFailure> { parse(("{}\n".repeat(501) + "bad").toByteArray()) }
        assertEquals("line 502 isn't a JSON object", e.message)
    }

    @Test fun keepsEmptyAndOversizedBatchRefusalsAndAcceptsFiveHundred() {
        assertEquals("no records to write", assertFailsWith<CommandFailure> { parse(" \r\n\t".toByteArray()) }.message)
        assertEquals("at most 500 records in one call", assertFailsWith<CommandFailure> { parse("{}\n".repeat(501).toByteArray()) }.message)
        assertEquals(500, parse("{}\n".repeat(500).toByteArray()).size)
    }
}
