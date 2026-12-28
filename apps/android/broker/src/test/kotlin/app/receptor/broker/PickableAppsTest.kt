package app.receptor.broker

import app.receptor.broker.apps.toPickableApps
import receptor.core.wire.Wire
import java.util.Locale
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class PickableAppsTest {
    private data class Entry(val pkg: String, val label: String)

    private fun pick(entries: List<Entry>) = toPickableApps(entries, Entry::pkg, Entry::label)

    private fun pickBeforeSharedEnumeration(entries: List<Entry>): List<Pair<String, String>> = entries
        .map { it.pkg }
        .distinct()
        .filter { it !in Wire.RECEPTOR_PACKAGES }
        .map { pkg -> pkg to entries.first { it.pkg == pkg }.label }
        .sortedBy { it.second.lowercase(Locale.ROOT) }

    @Test fun `the picker never offers Receptor's own apps`() {
        val entries = Wire.RECEPTOR_PACKAGES.map { Entry(it, "Receptor") } + Entry("com.example.mail", "Mail")
        assertEquals(listOf("com.example.mail" to "Mail"), pick(entries))
    }

    @Test fun `an app with several launcher activities is offered once`() {
        val entries = listOf(Entry("com.example.maps", "Maps"), Entry("com.example.maps", "Maps (work)"), Entry("com.example.mail", "Mail"))
        assertEquals(listOf("com.example.mail" to "Mail", "com.example.maps" to "Maps"), pick(entries))
    }

    @Test fun `apps are sorted by label ignoring case`() {
        val entries = listOf(Entry("c", "camera"), Entry("a", "Alarm"), Entry("b", "Battery"), Entry("d", "Calendar"))
        assertEquals(listOf("Alarm", "Battery", "Calendar", "camera"), pick(entries).map { it.second })
    }

    @Test fun `the shared enumeration offers the same apps in the same order as before`() {
        val packages = listOf("com.example.a", "com.example.b", "com.example.c", Wire.BROKER_PACKAGE, Wire.FRONT_SHELL_PACKAGE, "com.example.d")
        val labels = listOf("alpha", "Alpha", "Beta", "gamma", "Delta", "")
        for (seed in 0 until 200) {
            val random = Random(seed)
            val entries = List(random.nextInt(30)) { Entry(packages[random.nextInt(packages.size)], labels[random.nextInt(labels.size)]) }
            assertEquals(pickBeforeSharedEnumeration(entries), pick(entries), "seed $seed")
        }
    }
}
