package receptor.core.shared

import receptor.core.cli.UsageException
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhotoTextSearchTest {
    private fun find(text: String, query: String, maxChars: Int = PhotoTextSearch.MAX_SNIPPET_CHARS) =
        PhotoTextSearch.findSnippet(text, PhotoTextSearch.parseQueryTerms(query), maxChars)

    @Test fun `query terms are literal and every term must appear`() {
        assertEquals(listOf("One", "2"), PhotoTextSearch.parseQueryTerms(" \tOne\n 2 "))
        assertEquals("--text needs at least one word", assertFailsWith<UsageException> { PhotoTextSearch.parseQueryTerms(" \n ") }.message)
        assertEquals("C++ costs £5.00", find("  C++\n costs\t£5.00 ", "£5.00 C++"))
        assertNull(find("C++ costs £5x00", "£5.00"))
        assertNull(find("Two birds", "two cats"))
        assertNull(find("  ", "a"))
        assertNull(PhotoTextSearch.findSnippet("some words", emptyList()))
    }

    @Test fun `word boundaries include letters and digits in other scripts`() {
        assertEquals("ÉCOLE 東京", find("ÉCOLE 東京", "東京 école"))
        assertNull(find("école", "cole"))
        assertNull(find("東京都", "東京"))
        assertNull(find("cat٢", "cat"))
        assertNull(find("12", "2"))
        assertEquals("cat-dog", find("cat-dog", "dog cat"))
    }

    @Test fun `hidden digits cannot affect whether a search matches`() {
        val text = "Your verification code is 123456"
        assertNull(find(text, "123456"))
        assertNull(find(text, "verification 123456"))
        assertNull(find(text, "654321"))
        assertEquals("Your verification code is [code hidden]", find(text, "verification"))
        assertEquals("Order 123456", find("Order 123456", "123456"))
    }

    @Test fun `redaction sees hints outside the excerpt`() {
        val text = "Login code " + "details ".repeat(50) + "reference 123456"
        assertNull(find(text, "123456"))
        val snippet = assertNotNull(find(text, "reference"))
        assertContains(snippet, "reference [code hidden]")
        assertFalse(snippet.contains("Login"))
        assertFalse(snippet.contains("123456"))
    }

    @Test fun `the earliest matching term anchors a bounded excerpt even if requested last`() {
        val text = "before ".repeat(40) + "needle " + "after ".repeat(40) + "other"
        val snippet = assertNotNull(find(text, "other needle"))
        assertTrue(snippet.length <= 120)
        assertTrue(snippet.startsWith("…before "))
        assertTrue(snippet.endsWith(" after…"))
        assertContains(snippet, " needle ")
        assertFalse(snippet.contains("other"))
        assertNull(find(text, "missing needle"))
    }

    @Test fun `limits preserve the match when it fits and mark cut edges`() {
        assertEquals("needle…", find("needle followed by more words", "needle", 8))
        assertEquals("…needle", find("several preceding words needle", "needle", 8))
        assertEquals("…needle…", find("before needle after", "needle", 8))
        assertEquals("needle…", find("needle after", "needle", 7))
        assertEquals("…needle", find("before needle", "needle", 7))
        assertEquals("needle", find("before needle after", "needle", 6))
        assertEquals("nee", find("before needle after", "needle", 3))
        assertNull(find("needle", "needle", 0))
        assertEquals("needle", find("needle", "needle", 6))
    }
}
