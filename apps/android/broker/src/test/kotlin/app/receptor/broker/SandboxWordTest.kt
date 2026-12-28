package app.receptor.broker

import kotlin.test.Test
import kotlin.test.assertEquals

class SandboxWordTest {
    private val machinery = Regex("\\bslots?\\b|\\bthe shell\\b", RegexOption.IGNORE_CASE)

    private fun listUsing(texts: Map<String, String>): Map<String, String> = texts.filterValues { machinery.containsMatchIn(it) }

    @Test fun `no Receptor string shows the owner a slot or the shell as an actor`() {
        assertEquals(emptyMap(), listUsing(StringsXml.texts + StringsXml.textsFromApi36))
    }

    @Test fun `the check catches slots and the shell, not a shell command`() {
        assertEquals(setOf("slot", "actor"), listUsing(mapOf("slot" to "frees the slot", "actor" to "What the shell can open", "noun" to "Ran a shell command")).keys)
    }
}
