package receptor.core.cli

import receptor.core.Exit
import kotlin.test.assertFailsWith
import kotlin.test.Test
import kotlin.test.assertEquals

class ContentQueryInputTest {
    private fun args(vararg values: String) = Args.parse(values.toList(), listOf("projection", "where", "arg", "sort").map { Opt(it, "VALUE", "") })
    private fun projection(args: Args) = when (val value = ContentQueryInput.parse(args) {}.projection) {
        ContentQueryInput.Projection.All -> null
        is ContentQueryInput.Projection.Columns -> value.names
    }

    @Test fun keepsAllColumnsEmptyColumnsWhitespaceAndDuplicates() {
        assertEquals(null, projection(args()))
        assertEquals(listOf(""), projection(args("--projection=")))
        assertEquals(listOf("first", "", "first", ""), projection(args("--projection= first, ,first,")))
        assertEquals(listOf("last"), projection(args("--projection=ignored", "--projection=last")))
    }

    @Test fun keepsSqlTextAndRepeatedSelectionArgumentsVerbatim() {
        val input = ContentQueryInput.parse(args("content://contacts", "--where=first", "--where= x > ? ", "--arg=", "--arg=one", "--arg=one", "--sort= x DESC ")) {}
        assertEquals(" x > ? ", input.selection)
        assertEquals(listOf("", "one", "one"), input.selectionArgs)
        assertEquals(" x DESC ", input.sortOrder)
    }
    @Test fun keepsPermissiveContentUrisAndExactSchemeRefusals() {
        for (text in listOf("content:", "content://", "content:relative", "content://a/%bad", "content:#fragment:extra")) {
            assertEquals(text, ContentQueryInput.parse(args(text)) {}.uri.getOrThrow())
        }
        for (text in listOf("", "contacts", "Content://contacts", " content://contacts", "content", "https://contacts")) {
            val failure = assertFailsWith<CommandFailure> { ContentQueryInput.parse(args(text)) {}.uri.getOrThrow() }
            assertEquals(Exit.USAGE, failure.code)
            assertEquals("URIs start with content://", failure.message)
        }
        assertEquals("missing content URI (see 'receptor content uris')", assertFailsWith<UsageException> { ContentQueryInput.parse(args()) {}.uri.getOrThrow() }.message)
    }

    @Test fun keptUriFailuresRecordOneStableEventAndKeepOtherOptions() {
        val events = mutableListOf<String>()
        val input = ContentQueryInput.parse(args("private", "--projection=", "--where="), events::add)
        assertEquals(true, input.uri.isFailure)
        assertEquals("", input.selection)
        assertEquals(listOf(""), (input.projection as ContentQueryInput.Projection.Columns).names)
        assertEquals(listOf("Invalid command arguments"), events)
    }
    private fun ability(text: String): String? = when (val value = ContentQueryInput.parse(args(text)) {}.ability) {
        ContentQueryInput.Ability.None -> null
        is ContentQueryInput.Ability.Required -> value.id.key
    }

    @Test fun abilityHintsKeepTheirOriginalAuthorityHeuristic() {
        for ((text, expected) in listOf("content://sms/inbox" to "messages", "content://call_log/calls" to null, "content://contacts" to "contacts", "content://media/external" to "files", "content:sms" to null, "sms" to "messages", "" to null)) {
            assertEquals(expected, ability(text))
        }
    }

    @Test fun abilityHintsReadTheSameAuthorityTheProviderIsChosenBy() {
        for ((text, expected) in listOf("content://sms?x=1" to "messages", "content://sms#x" to "messages", "content://s%6Ds/inbox" to "messages", "content://contacts?x" to "contacts", "content://sms\\x/inbox" to "messages", "content://0@sms/inbox" to "messages", "content://user@contacts" to "contacts")) {
            assertEquals(expected, ability(text))
        }
    }
}
