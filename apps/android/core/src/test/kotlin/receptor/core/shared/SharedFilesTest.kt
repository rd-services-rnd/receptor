package receptor.core.shared

import receptor.core.cli.UsageException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SharedFilesTest {
    private val invoices = RequestWords.parse("this year's invoices")
    private val folder = PickedItem("Invoices", isFolder = true, uri = "content://docs/1")
    private val request = FileRequest.build("r1", "a", invoices, askedAtMs = 0)

    @Test fun `a request's words are one clean line without quotation marks`() {
        assertEquals("the 'big' 'folder'", RequestWords.parse(" the\n“big”\u202E \"folder\"").text)
        assertEquals("“tax”", RequestWords.parse("tax").quoted)
        for (raw in listOf("", "  ", "\"\"", "…", "a".repeat(RequestWords.MAX_CHARACTERS + 1))) assertFailsWith<UsageException> { RequestWords.parse(raw) }
    }

    @Test fun `the same words wait, other words are busy, and a decline is quiet for an hour`() {
        val asked = SharedFiles().withRequest(request, nowMs = 0)
        assertEquals(FileRequestDecision.Waiting(request), asked.decideRequest(RequestWords.parse("THIS year's invoices"), "a", 1))
        assertEquals(FileRequestDecision.Busy, asked.decideRequest(RequestWords.parse("photos"), "a", 1))
        assertEquals(FileRequestDecision.Ask, asked.decideRequest(invoices, "b", 1))
        assertEquals(FileRequestDecision.Ask, asked.decideRequest(invoices, "a", FileRequest.OPEN_MS))
        val declined = asked.withDecline("r1", atMs = 10)
        assertEquals(FileRequestDecision.Declined, declined.decideRequest(RequestWords.parse("photos"), "a", 11))
        assertEquals(FileRequestDecision.Ask, declined.decideRequest(invoices, "a", 10 + FileRequest.QUIET_AFTER_DECLINE_MS))
        assertTrue(declined.listOpenRequests(11).isEmpty())
    }

    @Test fun `a shared answer lasts while the item is still shared with that agent`() {
        val shared = SharedFiles().withRequest(request, 0).withItemForRequest(folder, "i1", request, atMs = 5)
        assertEquals("shared/Invoices", (shared.decideRequest(invoices, "a", 6) as FileRequestDecision.Shared).item.agentPath)
        assertEquals(FileRequestDecision.Ask, shared.withAccess("i1", "a", isShared = false).decideRequest(invoices, "a", 6))
        assertEquals(FileRequestDecision.Ask, shared.withoutItem("i1").decideRequest(invoices, "a", 6))
    }

    @Test fun `picking a known folder again keeps one item and adds the agent`() {
        val twice = SharedFiles().withItem(folder, "i1", listOf("a")).withItem(folder, "i2", listOf("a", "b"))
        assertEquals(listOf("a", "b"), twice.items.single().connectionIds)
        assertEquals("i1", twice.items.single().id)
    }

    @Test fun `names stay apart and never hold a slash`() {
        assertEquals("a b", ShownName.build("a/b", emptyList()))
        assertEquals("Report 3.pdf", ShownName.build("Report.pdf", listOf("report.pdf", "Report 2.PDF")))
        assertEquals("Shared", ShownName.build("..", emptyList()))
        assertEquals(".env 2", ShownName.build(".env", listOf(".env")))
    }

    @Test fun `picks stop at the limit`() {
        val photos = List(SharedFiles.MAX_PICKS - 1) { SharedPhoto("p$it", "content://p/$it", 1, 1) }
        val full = SharedFiles().withPhotos(photos).withItem(folder, "i1", emptyList())
        assertEquals(0, full.freePicks)
        assertEquals(full, full.withItem(folder.copy(uri = "content://docs/2"), "i2", emptyList()).withPhotos(listOf(SharedPhoto("x", "content://p/x", 1, 1))))
        assertEquals(full, full.withPhotos(photos.take(1)))
    }

    @Test fun `disconnecting an agent forgets its access and requests`() {
        val state = SharedFiles().withRequest(request, 0).withItem(folder, "i1", listOf("a", "b")).withoutConnection("a")
        assertEquals(listOf("b"), state.items.single().connectionIds)
        assertTrue(state.requests.isEmpty())
    }

    @Test fun `access approved before an agent has its sign-in is owed one more line, once`() {
        fun SharedFiles.listOwed() = listUncollectedItemsFor("a").map { it.id }
        val state = SharedFiles().withItem(folder, "i1", listOf("b")).withItem(folder.copy(uri = "content://docs/2"), "i2", listOf("a"))
        val approved = state.withApprovedAccess("i1", "a").withApprovedAccess("i2", "a")

        assertEquals(listOf("i1", "i2"), approved.listItemsFor("a").map { it.id })
        assertEquals(listOf("i1"), approved.listOwed(), "i2 was shared before")
        assertEquals(state.withAccess("i1", "a", isShared = true), approved.withCollectedAccess("a"))
        assertEquals(emptyList(), approved.withCollectedAccess("a").listOwed())
        assertEquals(listOf("i1"), approved.withCollectedAccess("b").listOwed())
        assertEquals(emptyList(), approved.withAccess("i1", "a", isShared = true).listOwed(), "shared by hand")
        assertEquals(emptyList(), approved.withAccess("i1", "a", isShared = false).listOwed())
        assertEquals(emptyList(), approved.withoutConnection("a").listOwed())
        assertEquals(listOf("i1"), SharedFiles.parse(approved.toStored()) { error(it) }.listOwed())
    }

    @Test fun `items shared by an older build owe no line`() {
        val stored = """{"items":[{"id":"i1","name":"Invoices","isFolder":true,"uri":"content://docs/1","connectionIds":["a"]}]}"""
        val state = SharedFiles.parse(stored) { error(it) }
        assertEquals(emptyList(), state.listUncollectedItemsFor("a"))
        assertEquals(state, state.withCollectedAccess("a"))
    }

    @Test fun `an old request is dropped when another is added`() {
        val next = request.copy(id = "r2", expiresAtMs = 3 * FileRequest.OPEN_MS)
        assertEquals(listOf(next), SharedFiles().withRequest(request, 0).withRequest(next, nowMs = 2 * FileRequest.OPEN_MS).requests)
    }

    @Test fun `the stored text reads back, and unreadable text is empty and logged`() {
        val state = SharedFiles(listOf(SharedPhoto("p1", "content://p/1", 4, 3, 9)))
            .withRequest(request, 0).withItemForRequest(folder, "i1", request, 1).withRequest(request.copy(id = "r2"), 2).withDecline("r2", 3)
        assertEquals(state, SharedFiles.parse(state.toStored()) { error(it) })
        assertEquals(SharedFiles.EMPTY, SharedFiles.parse(null) { error(it) })
        val failures = mutableListOf<String>()
        assertEquals(SharedFiles.EMPTY, SharedFiles.parse("{", failures::add))
        assertEquals(listOf("Invalid stored shared files"), failures)
    }

    @Test fun `only paths under shared mean what the owner shared`() {
        assertEquals(AgentPath.Shared(listOf("Invoices", "a.pdf")), AgentPath.parse("shared//Invoices/./a.pdf", "/home/a"))
        assertEquals(AgentPath.Own(listOf("shared", "x")), AgentPath.parse("~/shared/x", "/home/a"))
        assertEquals(AgentPath.Own(listOf("inbox")), AgentPath.parse("/home/a/inbox", "/home/a"))
        assertEquals(AgentPath.Own(emptyList()), AgentPath.parse("~", "/home/a"))
        for (raw in listOf("/etc/hosts", "shared/../x", "~/../x", "/home/ab", "a\u0000")) {
            assertTrue(assertFailsWith<receptor.core.cli.CommandFailure> { AgentPath.parse(raw, "/home/a") }.message.orEmpty().contains("can't reach"))
        }
        assertFalse(AgentPath.isShared("~/shared/x"))
        assertNull(SharedFiles().findItem("x"))
    }
}
