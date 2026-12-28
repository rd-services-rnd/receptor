package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals

class HashLineCommentsTest {
    private fun bodies(source: String) = HashLineComments.parse(source).map { it.body }

    @Test fun `finds whole-line and trailing comments`() {
        assertEquals(listOf("one", "two"), bodies("# one\nkey: value # two\n-keep class a.** { *; }"))
    }

    @Test fun `an apostrophe inside a word opens no quote`() {
        assertEquals(listOf("after"), bodies("name: Don't stop # after"))
    }

    @Test fun `hashes inside quoted values and words are code`() {
        assertEquals(emptyList(), bodies("a: \"# no\"\nb: '# no'\nc: x#y\nd: ${'$'}{{ github.ref }}"))
    }
}
