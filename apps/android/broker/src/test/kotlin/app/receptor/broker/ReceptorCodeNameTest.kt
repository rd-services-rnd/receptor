package app.receptor.broker

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class ReceptorCodeNameTest {
    private val retiredNames = Regex("\\bShell\\b|(?i:connection service)")

    private fun listUsing(texts: Map<String, String>): Map<String, String> = texts.filterValues { retiredNames.containsMatchIn(it) }

    @Test fun `no Receptor string calls the runtime app the Shell or the connection service`() {
        assertEquals(emptyMap(), listUsing(StringsXml.texts + StringsXml.textsFromApi36))
    }

    @Test fun `no Receptor Code string calls itself the Shell or the connection service`() {
        assertEquals(emptyMap(), listUsing(StringsXml.runtimeTexts))
    }

    @Test fun `Android names the runtime app Receptor Code from its one string`() {
        val labels = Regex("<application[^>]*android:label=\"([^\"]*)\"").findAll(File("../runtime/src/main/AndroidManifest.xml").readText()).map { it.groupValues[1] }.toList()
        assertEquals(listOf("@string/runtime_app_name"), labels)
        assertEquals("Receptor Code", StringsXml.runtimeTexts["runtime_app_name"])
    }

    @Test fun `the check catches both retired names as whole words only`() {
        val texts = mapOf("shell" to "Receptor Shell", "service" to "The Connection service stopped", "inside" to "Shellfish", "lower" to "run a shell command")
        assertEquals(setOf("shell", "service"), listUsing(texts).keys)
    }
}
