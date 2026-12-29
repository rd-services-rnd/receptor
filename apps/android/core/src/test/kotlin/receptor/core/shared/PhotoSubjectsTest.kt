package receptor.core.shared

import receptor.core.cli.Reason
import receptor.core.cli.UsageException
import receptor.core.shared.PhotoSearchAvailability.FAILED
import receptor.core.shared.PhotoSearchAvailability.PREPARING
import receptor.core.shared.PhotoSearchAvailability.READY
import receptor.core.shared.PhotoSearchAvailability.UNAVAILABLE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhotoSubjectsTest {
    @Test fun unavailableSearchesTakePriorityAndNeverSuggestEnablingThem() {
        val state = PhotoSearchState(PhotoSearchSettings(true, true), UNAVAILABLE, UNAVAILABLE)
        assertEquals("photo subject search: off, photo text search: off", state.toStatusLine())
        val failure = requireNotNull(state.findRefusal(true, true, "Owner"))
        assertEquals(Reason.UNAVAILABLE, failure.refusal)
        assertEquals("Photo subject and text search aren't available on this phone.", failure.message)
        assertNull(failure.hint)
        val detail = " on this phone, so these are filtered by date only. " +
            "To see what's in recent ones, look through numbered sheets with --sheet."
        assertEquals("Note: subject and text search aren't available$detail", state.dateOnlyNote())
        for (switch in PhotoSearchSwitch.entries) {
            val subject = switch == PhotoSearchSwitch.SUBJECT
            val other = if (subject) "text" else "subject"
            val mixed = if (subject) state.copy(textAvailability = READY) else state.copy(subjectAvailability = READY)
            val problem = "Note: ${switch.key} search isn't available"
            assertEquals("$problem$detail", mixed.dateOnlyNote())
            val off = mixed.copy(settings = PhotoSearchSettings())
            assertEquals("$problem and $other search is off$detail To search all of them, the owner can turn $other search on in Receptor.", off.dateOnlyNote())
            assertEquals(Reason.UNAVAILABLE, off.findRefusal(true, true, "Owner")?.refusal)
        }
    }

    @Test fun pendingSearchesRefuseOnlyAfterCheckingTheOwnerSettings() {
        val state = PhotoSearchState(PhotoSearchSettings(true, true), PREPARING, FAILED)
        val failure = requireNotNull(state.findRefusal(true, true, "Owner"))
        assertEquals(Reason.UNAVAILABLE, failure.refusal)
        assertEquals("This phone couldn't download what it needs for photo search.", failure.message)
        assertEquals("It will try again later.", failure.hint)
        assertEquals("photo subject search: on, photo text search: download failed", state.toStatusLine())
        assertEquals(Reason.ABILITY_OFF, state.copy(settings = PhotoSearchSettings(true)).findRefusal(true, true, "Owner")?.refusal)
        assertNull(state.findRefusal(false, false, "Owner"))
    }

    private val subjects = listOf("Red fox", "Fox terrier", "Foxglove", "Blue bird")

    @Test fun `labels match all whole words in any order`() {
        assertEquals(listOf("café", "東京", "42"), PhotoSubjects.normalizeWords(" CAFÉ/東京_42..."))
        val words = PhotoSubjects.requireKnown("FOX", subjects)
        assertEquals(listOf("fox"), words)
        assertTrue(PhotoSubjects.matchesLabel("Red fox", words))
        assertTrue(PhotoSubjects.matchesLabel("Fox terrier", words))
        assertFalse(PhotoSubjects.matchesLabel("Foxglove", words))
        assertEquals(listOf("fox", "red"), PhotoSubjects.requireKnown("fox-RED", subjects))
        assertFalse(PhotoSubjects.matchesLabel("Fox", emptyList()))
        assertFalse(PhotoSubjects.matchesLabel("Fox", listOf("fox", "red")))
        assertFalse(PhotoSubjects.matchesLabel("Fox", listOf("fo")))
    }

    @Test fun `queries need a word and unknown labels suggest the catalogue`() {
        assertEquals("--subject needs a word", assertFailsWith<UsageException> { PhotoSubjects.requireKnown("-", subjects) }.message)
        assertEquals("--subject needs a word", assertFailsWith<UsageException> { PhotoSubjects.requireKnown(" ", subjects) }.message)
        assertEquals(
            "Unknown subject 'owl'. Run 'receptor photos subjects' to see all.",
            assertFailsWith<UsageException> { PhotoSubjects.requireKnown(" owl ", emptyList()) }.message,
        )
    }

    @Test fun `suggestions prefer prefixes then substrings then nearby words and break ties alphabetically`() {
        val known = listOf("Hat", "Cat", "Wild bet", "Wombat", "Battery", "Bird", "Cat")
        val expected = listOf("Battery", "Wombat", "Cat", "Hat", "Wild bet")
        assertEquals(expected, PhotoSubjects.suggestClosest("bat", known))
        assertEquals(expected.take(3), PhotoSubjects.suggestClosest("BAT", known.reversed(), 3))
        assertEquals(emptyList(), PhotoSubjects.suggestClosest("bat", known, 0))
        assertEquals("Red fox", PhotoSubjects.suggestClosest("foz", subjects, 1).single())
    }

    @Test fun `only distinct matches meeting the threshold survive in confidence order`() {
        val labels = listOf(
            PhotoLabel("Fox", 0.7f), PhotoLabel("Fox terrier", 0.8f), PhotoLabel("Fox", 0.8f),
            PhotoLabel("Red fox", 0.69f), PhotoLabel("Foxglove", 1f), PhotoLabel("Arctic fox", 0.7f),
        )
        assertEquals(listOf("Fox", "Fox terrier", "Arctic fox"), PhotoSubjects.listMatchingLabels(labels, listOf("fox")))
        assertEquals(listOf("Red fox"), PhotoSubjects.listMatchingLabels(labels, listOf("red"), 0.6f))
    }

    @Test fun `switches are independent and only requested searches can be refused`() {
        assertFalse(PhotoSearchSettings().isAnyOn)
        val settings = PhotoSearchSettings(isTextOn = true)
        assertTrue(settings.isAnyOn)
        assertTrue(settings.isOn(PhotoSearchSwitch.TEXT))
        assertFalse(settings.isOn(PhotoSearchSwitch.SUBJECT))
        assertEquals("photo subject search: off, photo text search: on", settings.toStatusLine())
        assertNull(settings.findRefusal(false, true, "Owner"))
        assertEquals("Photo subject search is off on this phone.", settings.findRefusal(true, true, "Owner")?.message)
        assertEquals("Photo text search is off on this phone.", PhotoSearchSettings(true).findRefusal(true, true, "Owner")?.message)
    }
}
