package receptor.core.cli

import receptor.core.cli.health.HealthRecordInput
import receptor.core.cli.health.HealthWriteInput
import receptor.core.cli.health.WritableHealthType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class HealthWriteInputTest {
    private val options = (listOf("id", "from") + HealthRecordInput.OPTION_NAMES).map { Opt(it, "VALUE", "") }

    @Test fun parsesTheLastOptionValueAndKeepsDescriptionAndSavedFields() {
        val input = HealthWriteInput.parse(Args.parse(listOf("weight", "--id=old", "--id= new ", "--kg=82.5", "--notes=Note"), options)) {}
        assertEquals("weight", input.name)
        assertEquals(WritableHealthType.WEIGHT, input.type.getOrThrow())
        assertEquals(false, input.hasFromOption)
        val record = assertIs<HealthWriteInput.Source.Record>(input.source.getOrThrow()).input
        assertEquals("new", record.id.getOrThrow())
        assertEquals(mapOf("id" to " new ", "kg" to "82.5", "notes" to "Note"), record.fields)
        assertEquals(record.fields, input.fields)
    }

    @Test fun stdinIgnoresCommandRecordFieldsAndKeepsSourceFailureBehindTypeFailure() {
        val failures = mutableListOf<String>()
        val stdin = HealthWriteInput.parse(Args.parse(listOf("weight", "--from=-", "--kg=bad", "--time=bad"), options), failures::add)
        assertEquals(HealthWriteInput.Source.Stdin, stdin.source.getOrThrow())
        assertEquals(emptyList(), failures)
        val invalid = HealthWriteInput.parse(Args.parse(listOf("unknown", "--from=file"), options), failures::add)
        assertEquals("can't write 'unknown'; writable types: weight, body_fat, exercise, nutrition", assertFailsWith<CommandFailure> { invalid.type.getOrThrow() }.message)
        assertEquals("--from takes - (stdin); use: --from - < file.jsonl", assertFailsWith<CommandFailure> { invalid.source.getOrThrow() }.message)
        assertEquals(List(2) { "Invalid command arguments" }, failures)
        val missing = HealthWriteInput.parse(Args.parse(emptyList(), options)) {}
        assertEquals("missing record type (weight, body_fat, exercise or nutrition)", assertFailsWith<UsageException> { missing.type.getOrThrow() }.message)
    }

    @Test fun jsonStructureFailsBeforeRecordsButBadRecordFieldsStayOrderedAndLogged() {
        val failures = mutableListOf<String>()
        val bytes = """{"id":"first","kg":82.5}
            {"kg":"bad"}
            {"id":"third","kg":83}
        """.trimIndent().toByteArray()
        val records = HealthWriteInput.parseRecords(bytes, WritableHealthType.WEIGHT, failures::add)
        assertEquals(3, records.size)
        assertEquals("first", records[0].id.getOrThrow())
        assertEquals(82.5, assertIs<HealthRecordInput.Body.Weight>(records[0].body).kg.getOrThrow())
        assertEquals("item 2: an id is required, so that sending the same record twice updates it instead of adding a copy",
            assertFailsWith<CommandFailure> { records[1].id.getOrThrow() }.message)
        assertEquals("third", records[2].id.getOrThrow())
        assertEquals(List(2) { "Invalid command arguments" }, failures)
        assertEquals("line 2 isn't a JSON object", assertFailsWith<CommandFailure> {
            HealthWriteInput.parseRecords("{}\n[]".toByteArray(), WritableHealthType.WEIGHT, failures::add)
        }.message)
        assertEquals(List(2) { "Invalid command arguments" }, failures)
    }
}
