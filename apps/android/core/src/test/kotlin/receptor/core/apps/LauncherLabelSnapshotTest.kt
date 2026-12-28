package receptor.core.apps

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LauncherLabelSnapshotTest {
    private data class Entry(val id: Int, val pkg: String, val label: String)

    @Test fun `each app is listed once under its first label, hidden apps are left out and labels sort ignoring case`() {
        val labels = listOf("", "a", "A", "z", " Label ", "日本語", "line\nnext")
        for (seed in 0 until 256) {
            val random = Random(seed)
            val entries = List(random.nextInt(41)) { Entry(it, "app.${random.nextInt(7)}", labels[random.nextInt(labels.size)]) }
            val hidden = (0..6).filter { (it + seed) % 3 == 0 }.map { "app.$it" }.toSet()
            val firstOfEachApp = entries.groupBy { it.pkg }.values.map { it.first() }
            val expected = firstOfEachApp.filter { it.pkg !in hidden }.sortedBy { it.label.lowercase() }.map { it.pkg to it.label }
            val calls = mutableListOf<String>()
            assertEquals(expected, listLabels(entries, hidden, calls), "seed $seed")
            assertEquals(entries.flatMap(::listReads) + firstOfEachApp.map { "hidden:${it.pkg}" }, calls, "seed $seed")
        }
    }

    @Test fun `a label that can't be read stops the list there`() {
        val entries = List(5) { Entry(it, "app.$it", "Label $it") }
        for (failureAt in entries.indices) {
            val calls = mutableListOf<String>()
            assertFailsWith<IllegalStateException> { listLabels(entries, emptySet(), calls, failureAt) }
            assertEquals(entries.take(failureAt + 1).flatMap(::listReads), calls)
        }
    }

    private fun listReads(entry: Entry): List<String> = listOf("package:${entry.id}", "label:${entry.id}")

    private fun listLabels(entries: List<Entry>, hidden: Set<String>, calls: MutableList<String>, failureAt: Int? = null): List<Pair<String, String>> =
        AppLabels.listLauncherLabels(
            entries,
            { calls += "package:${it.id}"; it.pkg },
            { calls += "label:${it.id}"; if (it.id == failureAt) error("label unavailable") else it.label },
            { calls += "hidden:$it"; it in hidden },
        )
}
