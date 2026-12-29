package receptor.core.shared

import kotlinx.coroutines.test.runTest
import receptor.core.Exit
import receptor.core.activity.ActivityItem
import receptor.core.activity.ActivitySubject
import receptor.core.cli.Call
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.FakeIo
import receptor.core.cli.Io
import receptor.core.cli.IoFailure
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.items.ReadHarness
import receptor.core.shared.PhotoSearchAvailability.FAILED
import receptor.core.shared.PhotoSearchAvailability.PREPARING
import receptor.core.shared.PhotoSearchAvailability.READY
import receptor.core.shared.PhotoSearchAvailability.UNAVAILABLE
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class SharedFileCommandsTest {
    private class Tree(private val files: Map<String, ByteArray>, private val modifiedMs: Long = 0) : FilePlace {
        override suspend fun find(parts: List<String>): FileFacts? {
            val path = parts.joinToString("/")
            files[path]?.let { return FileFacts(parts.lastOrNull().orEmpty(), false, it.size.toLong(), modifiedMs) }
            return FileFacts(parts.lastOrNull().orEmpty(), true, null, modifiedMs).takeIf { path.isEmpty() || files.keys.any { it.startsWith("$path/") } }
        }

        override suspend fun list(parts: List<String>): List<FileFacts> {
            val prefix = parts.joinToString("") { "$it/" }
            return files.keys.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix).substringBefore('/') }.distinct().mapNotNull { find(parts + it) }
        }

        override suspend fun <T> read(parts: List<String>, use: suspend (InputStream) -> T): T = use(ByteArrayInputStream(files.getValue(parts.joinToString("/"))))
    }

    private class Requests : FileRequests {
        var state = SharedFiles()
        var refusal: CommandFailure? = null
        val shown = mutableListOf<String>()
        override fun findAbilityRefusal(call: Call) = refusal
        override fun decide(request: FileRequest): FileRequestDecision {
            val decision = state.decideRequest(request.words, request.connectionId, 0)
            if (decision == FileRequestDecision.Ask) state = state.withRequest(request, 0)
            return decision
        }
        override fun showToOwner(request: FileRequest, agentName: String) { shown += "$agentName ${request.words.quoted}" }
        override val ownerName = "Sam"
    }

    private val invoices = SharedItem("i1", "Invoices", true, "content://1", listOf("a"))
    private val others = SharedItem("i2", "Private", true, "content://2", listOf("b"))
    private var shared = SharedFiles(items = listOf(invoices, others))
    private var own: FilePlace? = Tree(mapOf("note.txt" to "own".toByteArray(), "inbox/x.txt" to "x".toByteArray()))
    private val requests = Requests()
    private val tainted = mutableListOf<String>()
    private val tree = Tree(mapOf("2026/a.txt" to "hello".toByteArray(), "big.txt" to ByteArray(FilesRead.MAX_PRINTED_BYTES + 1) { 'a'.code.toByte() }, "b.bin" to byteArrayOf(0, 1)))
    private val files = ReachableFiles({ shared }, { tree }, { own })
    private val audit = receptor.core.audit.AuditLog(receptor.core.audit.MemoryAuditStore()) { 0 }
    private lateinit var marked: Call
    private val mark: suspend (Call) -> Unit = { marked = it; tainted += it.command.name }
    private val photos = PhotoCommandStore { shared }
    private val search = PhotosSearch(photos, { ZoneOffset.UTC }, { "Sam" }, mark)
    private val phone = ReadHarness(1_000, listOf(
        FilesList(files, { ZoneOffset.UTC }, mark), FilesRead(files) { tainted += it.command.name }, FilesRequest(requests, { "r1" }, { audit }, mark),
        PhotosSubjects(photos::listKnownSubjects), search, PhotosGet(photos, mark), PhotosSheet(photos, mark),
    ))

    private suspend fun listPaths(vararg words: String): List<String> {
        assertEquals(Exit.OK, phone.run("files", "list", *words), phone.error)
        return phone.rows.map { it.getValue("path").toString().trim('"') }
    }

    @Test fun `a list without a path has the shared items, then the agent's own files`() = runTest {
        assertEquals(listOf("shared/Invoices", "inbox", "note.txt"), listPaths())
        assertEquals(listOf("shared/Invoices"), listPaths("shared"))
        assertEquals(listOf("shared/Invoices/2026", "shared/Invoices/b.bin", "shared/Invoices/big.txt"), listPaths("shared/Invoices"))
        assertEquals(listOf("inbox/x.txt"), listPaths("inbox"))
        assertEquals(ReadHarness.listPinnedFields("files list"), phone.rows.single().keys.toList())
        own = null
        assertEquals(listOf("shared/Invoices"), listPaths())
        assertEquals(Exit.FAILED, phone.run("files", "list", "inbox"))
        assertContains(phone.error, "Use exec with ls and cat")
    }

    @Test fun `an agent's own folder called shared is listed by a path that opens it`() = runTest {
        own = Tree(mapOf("shared/Invoices/own.txt" to "mine".toByteArray()))
        assertEquals(listOf("shared/Invoices", "~/shared"), listPaths())
        assertEquals(listOf("~/shared/Invoices"), listPaths("~/shared"))
        assertEquals(listOf("~/shared/Invoices/own.txt"), listPaths("~/shared/Invoices"))
        assertEquals(Exit.OK, phone.run("files", "read", "~/shared/Invoices/own.txt"))
        assertEquals("mine", phone.io.out.toString())
    }

    @Test fun `an agent reads only what was shared with it`() = runTest {
        assertEquals(Exit.OK, phone.run("files", "read", "shared/Invoices/2026/a.txt"))
        assertEquals("hello", phone.io.out.toString())
        assertEquals(listOf("files read"), tainted)
        for ((path, message) in mapOf(
            "shared/Private/x" to "can't reach shared/Private/x", "shared/Invoices/none" to "can't find shared/Invoices/none", "shared/Invoices" to "is a folder",
            "shared/Invoices/big.txt" to "too big to print", "shared/Invoices/b.bin" to "isn't text", "/data/x" to "can't reach", "shared/../x" to "can't reach",
        )) {
            assertEquals(Exit.FAILED, phone.run("files", "read", path), path)
            assertContains(phone.error, message)
        }
    }

    @Test fun `asking for a folder waits, then answers with its path`() = runTest {
        assertEquals(Exit.OK, phone.run("files", "request", "this year's invoices"))
        assertEquals("""{"state":"waiting","expires":"1970-01-02T00:00:01Z"}""", phone.rows.single().toString())
        assertEquals(listOf("Agent “this year's invoices”"), requests.shown)
        assertEquals(Exit.OK, phone.run("files", "request", "this year's invoices"))
        assertEquals(1, requests.shown.size)
        assertEquals(Exit.RETRY_LATER, phone.run("files", "request", "photos"))
        requests.state = requests.state.withItemForRequest(PickedItem("Invoices", true, "content://1"), "i1", requests.state.requests.single(), 1)
        assertEquals(Exit.OK, phone.run("files", "request", "this year's invoices"))
        assertEquals("""{"state":"shared","path":"shared/Invoices"}""", phone.rows.single().toString())
    }

    @Test fun `a declined request names the owner, and an ability that is off refuses first`() = runTest {
        phone.run("files", "request", "tax")
        requests.state = requests.state.withDecline("r1", 0)
        assertEquals(Reason.DECLINED.exit, phone.run("files", "request", "tax"))
        assertContains(phone.error, "Sam didn't share anything.")
        requests.refusal = receptor.core.cli.Reasons.fail(Reason.ABILITY_OFF, "off")
        assertEquals(Reason.ABILITY_OFF.exit, phone.run("files", "request", "other"))
        assertEquals(1, requests.shown.size)
    }

    @Test fun `photo help includes all shared photos`() {
        assertEquals("Photos the owner shared with you, newest first", search.summary)
    }

    @Test fun `photos are listed newest first between two times and saved as a copy`() = runTest {
        shared = shared.copy(photos = listOf(SharedPhoto("p0", "content://p/0", 4, 3), SharedPhoto("p1", "content://p/1", 4, 3, 1_000), SharedPhoto("p2", "content://p/2", 4, 3, 90_000_000)))
        assertEquals(Exit.OK, phone.run("photos", "search"))
        assertEquals(null, marked.activitySubject)
        assertEquals(listOf("p2", "p1", "p0"), phone.rows.map { it.getValue("id").toString().trim('"') })
        assertEquals(listOf("id", "time", "width", "height", "kind"), phone.rows.first().keys.toList())
        assertEquals(Exit.OK, phone.run("photos", "search", "--until", "1970-01-01T12:00"))
        assertEquals("1970-01-01T00:00:01Z", phone.rows.single().getValue("time").toString().trim('"'))
        assertEquals(Exit.OK, phone.run("photos", "get", "p1"))
        assertEquals(ReadHarness.listPinnedFields("photos get"), phone.rows.single().keys.toList())
        assertEquals(listOf("photos search", "photos search", "photos get"), tainted)
        assertEquals(mapOf("~/.receptor/out/photo-p1.jpg" to listOf<Byte>(1, 2)), phone.io.files.mapValues { (_, bytes) -> bytes.toList() })
        for ((id, message) in mapOf("p2" to "Couldn't open", "p9" to "No photo with id p9")) {
            assertEquals(Exit.FAILED, phone.run("photos", "get", id))
            assertContains(phone.error, message)
        }
    }

    @Test fun `date only notes name exactly the searches that are off`() = runTest {
        val middle = " off on this phone, so these are filtered by date only. " +
            "To see what's in recent ones, look through numbered sheets with --sheet. To search all of them, the owner can turn "
        photos.searchResult = PhotoSearchResult(listOf(PhotoSearchHit(photos.folderPhoto)), PhotoSearchCoverage(1, 1))
        for ((settings, note) in listOf(
            PhotoSearchSettings() to "Note: subject and text search are${middle}search on in Receptor.",
            PhotoSearchSettings(isTextOn = true) to "Note: subject search is${middle}subject search on in Receptor.",
            PhotoSearchSettings(isSubjectOn = true) to "Note: text search is${middle}text search on in Receptor.",
            PhotoSearchSettings(true, true) to "",
        )) {
            photos.searchSettings = settings
            assertEquals(Exit.OK, phone.run("photos", "search"))
            assertEquals(note, phone.error.trim())
        }
    }

    @Test fun `disabled searches refuse before validating or reading photos`() = runTest {
        for (flag in listOf("subject", "text")) {
            assertEquals(Reason.ABILITY_OFF.exit, phone.run("photos", "search", "--$flag", "???"))
            assertContains(phone.error, Reason.ABILITY_OFF.key)
            assertContains(phone.error, "Photo $flag search is off on this phone.")
            assertContains(phone.error, "Sam can turn photo $flag search on in Receptor.")
            assertContains(phone.error, "look through numbered sheets with --sheet")
        }
        assertEquals(Reason.ABILITY_OFF.exit, phone.run("photos", "search", "--subject", "Cat", "--text", "sale"))
        assertContains(phone.error, "Photo subject and text search are off on this phone.")
        assertContains(phone.error, "Sam can turn photo search on in Receptor.")
        assertEquals(null, photos.lastRequest)
        assertEquals(emptyList(), tainted)
    }

    @Test fun `only enabled pending searches recheck availability before reading photos`() = runTest {
        photos.subjectAvailability = PREPARING
        assertEquals(Reason.ABILITY_OFF.exit, phone.run("photos", "search", "--subject", "Cat"))
        photos.searchSettings = PhotoSearchSettings(true)
        assertEquals(Reason.ABILITY_OFF.exit, phone.run("photos", "search", "--subject", "Cat", "--text", "word"))
        photos.subjectAvailability = UNAVAILABLE
        assertEquals(Reason.UNAVAILABLE.exit, phone.run("photos", "search", "--subject", "Cat"))
        assertContains(phone.error, "Photo subject search isn't available on this phone.")
        assertEquals(0, photos.checks)
        for (status in listOf(PREPARING, FAILED)) {
            photos.subjectAvailability = status
            assertEquals(Reason.UNAVAILABLE.exit, phone.run("photos", "search", "--subject", "Cat"))
            assertContains(phone.error, if (status == FAILED) "This phone couldn't download what it needs for photo search."
                else "Photo subject search is still getting ready on this phone.")
            assertContains(phone.error, if (status == FAILED) "It will try again later." else "Try again later.")
            assertEquals(null, photos.lastRequest)
        }
        photos.refreshedAvailability = READY
        assertEquals(Exit.OK, phone.run("photos", "search", "--subject", "Cat"))
        assertEquals("Cat", photos.lastRequest?.subject)
        assertEquals(3, photos.checks)
    }

    @Test fun `invalid searches stop before the store reads any photos`() = runTest {
        photos.searchSettings = PhotoSearchSettings(true, true)
        assertEquals(Exit.USAGE, phone.run("photos", "search", "--subject", "ca"))
        assertContains(phone.error, "Unknown subject 'ca'. Closest: Cat, Dog. Run 'receptor photos subjects' to see all.")
        assertEquals(Exit.USAGE, phone.run("photos", "search", "--text", "  "))
        assertContains(phone.error, "--text needs at least one word")
        assertEquals(null, photos.lastRequest)
    }

    @Test fun `combined search passes the caller and one extra row and reports partial coverage`() = runTest {
        photos.searchSettings = PhotoSearchSettings(true, true)
        val hit = PhotoSearchHit(photos.folderPhoto, listOf("Cat"), "sale today")
        photos.searchResult = PhotoSearchResult(listOf(hit, hit.copy(photo = photos.folderPhoto.copy(id = "f_2"))), PhotoSearchCoverage(1200, 3000, 1, true))
        assertEquals(Exit.OK, phone.run("photos", "search", "--subject", "cat", "--text", "sale", "--limit", "1", "--since", "1970-01-01T00:00"))
        assertEquals(PhotoSearchRequest("a", "cat", "sale", 0, null, 2), photos.lastRequest)
        assertEquals(ReadHarness.listPinnedFields("photos search") - "number", phone.rows.single().keys.toList())
        assertEquals(
            """{"id":"f_1","time":"1970-01-01T00:00:01Z","width":40,"height":30,"kind":"photo","path":"shared/Invoices/a.jpg","labels":["Cat"],"snippet":"sale today"}""",
            phone.rows.single().toString(),
        )
        assertEquals("Note: there are more. Use --limit for more than 1.\nNote: 1,200 of 3,000 photos searched so far. To see what's in recent ones, look through numbered sheets with --sheet.\n" +
            "Note: 1 photo couldn't be read.\nNote: part of a shared folder couldn't be read, so some photos may be missing.\n", phone.error)
        assertEquals(listOf("photos search"), tainted)
    }

    @Test fun `an unfinished search never claims that nothing matches`() = runTest {
        photos.searchSettings = PhotoSearchSettings(true, true)
        val none = "(none among the photos"
        val unfinished = "(no matches in the photos searched so far)"
        for ((coverage, expected) in listOf(
            PhotoSearchCoverage(12, 300) to unfinished, PhotoSearchCoverage(299, 300, 1) to unfinished, PhotoSearchCoverage(300, 300) to none,
        )) {
            photos.searchResult = PhotoSearchResult(emptyList(), coverage)
            assertEquals(Exit.OK, phone.runAsText("photos", "search", "--subject", "Cat"))
            assertContains(phone.output, expected)
        }
    }

    @Test fun `a search says when no photos are shared, unless dates or an unread folder could explain it`() = runTest {
        val note = "Note: Sam hasn't shared any photos with Receptor yet. To ask for a folder or file, run receptor files request \"<what you need>\"."
        photos.searchResult = PhotoSearchResult(emptyList(), PhotoSearchCoverage(0, 0))
        assertEquals(Exit.OK, phone.run("photos", "search"))
        assertEquals(note, phone.error.trim())
        assertEquals(Exit.OK, phone.run("photos", "search", "--since", "1970-01-01T00:00"))
        assertFalse(note in phone.error)
        photos.searchResult = PhotoSearchResult(emptyList(), PhotoSearchCoverage(0, 0, hasUnreadableFolder = true))
        assertEquals(Exit.OK, phone.run("photos", "search"))
        assertFalse(note in phone.error)
    }

    @Test fun `search numbers only displayed photos and saves their sheet`() = runTest {
        val hits = (1..49).map { PhotoSearchHit(photos.folderPhoto.copy(id = "p$it"), listOf("Cat"), "sale") }
        photos.searchResult = PhotoSearchResult(hits, PhotoSearchCoverage(49, 49))
        assertEquals(Exit.OK, phone.run("photos", "search", "--sheet", "sheet.jpg"))
        assertEquals(PhotoSheetRequest("a", (1..48).map { "p$it" }, false), photos.sheetRequest)
        assertEquals(ReadHarness.listPinnedFields("photos search"), phone.rows.first().keys.toList())
        assertEquals((1..48).map { it.toString() } + listOf(null), phone.rows.map { it["number"]?.toString() })
        assertEquals(1, phone.error.lines().count { it == "Note: contact sheet shows the first 48 photos." })
        assertContains(phone.error, "Note: contact sheet saved to sheet.jpg (80x60, 2 bytes).")
        assertEquals(listOf<Byte>(3, 4), phone.io.files.getValue("sheet.jpg").toList())
        assertEquals(listOf("photos search"), tainted)
        assertEquals(ActivitySubject(ActivityItem.File("sheet.jpg")), marked.activitySubject)
        assertEquals("Listed photos with a contact sheet of 48 photos", search.describe(marked).done)
        assertEquals(Exit.OK, phone.run("photos", "search", "--sheet", "one.jpg", "--limit", "1"))
        assertEquals(listOf("p1"), photos.sheetRequest?.photoIds)
        assertEquals("Listed photos with a contact sheet of 1 photo", search.describe(marked).done)
    }

    @Test fun `matching sheet and list paths fail before touching the store`() = runTest {
        val registry = CommandRegistry({}, { null }).apply { add(search) }
        for ((sheet, out) in listOf(
            "out.jpg" to "out.jpg", "./out.jpg" to "out.jpg", "dir/../out.jpg" to "out.jpg",
            "~/out.jpg" to "/home/agent/out.jpg", "out.jpg" to "/home/agent/work/out.jpg",
        )) {
            val output = FakeIo()
            val io = object : Io by output {
                override val home = "/home/agent"
                override val cwd = "/home/agent/work"
            }
            val args = listOf("photos", "search", "--sheet", sheet, "--out", out)
            assertEquals(Exit.USAGE, registry.dispatch(args, Caller("a", "Agent", ""), io))
            assertContains(output.err.toString(), "--sheet and --out need different file paths")
            assertEquals(0, photos.calls)
        }
    }

    @Test fun `empty searches save no sheet and bad paths fail before search`() = runTest {
        for (path in listOf("", "dir/")) assertEquals(Exit.USAGE, phone.run("photos", "search", "--sheet", path))
        assertEquals(null, photos.lastRequest)
        assertEquals(Exit.OK, phone.run("photos", "search", "--sheet", "empty.jpg"))
        assertEquals(null, marked.activitySubject)
        assertContains(phone.error, "Note: no photos matched, so no contact sheet was saved.")
        assertEquals(emptySet(), phone.io.files.keys)
        shared = shared.copy(photos = listOf(SharedPhoto("p1", "image", 4, 3)))
        val denied = object : Io by phone.io {
            override suspend fun writeFile(path: String, data: ByteArray): String = throw IoFailure(Exit.DENIED, "Denied")
        }
        val registry = CommandRegistry({}, { null }).apply { add(search) }
        assertEquals(Exit.DENIED, registry.dispatch(listOf("photos", "search", "--sheet", "x"), Caller("a", "Agent", ""), denied))
        assertEquals(null, marked.activitySubject)
    }

    @Test fun `selected photos keep their order and require two to forty eight ids`() = runTest {
        assertEquals(Exit.USAGE, phone.run("photos", "sheet", "p1"))
        assertEquals(Exit.USAGE, phone.run("photos", "sheet", *Array(49) { "p$it" }))
        assertEquals(null, photos.sheetRequest)
        assertEquals(Exit.OK, phone.run("photos", "sheet", "p1", "p2"))
        assertEquals(PhotoSheetRequest("a", listOf("p1", "p2"), true), photos.sheetRequest)
        assertEquals(ReadHarness.listPinnedFields("photos sheet"), phone.rows.single().keys.toList())
        assertEquals("""[{"number":1,"id":"p1"},{"number":2,"id":"p2"}]""", phone.rows.single()["photos"].toString())
        assertEquals(listOf<Byte>(3, 4), phone.io.files.getValue("~/.receptor/out/photo-sheet-1.jpg").toList())
        assertEquals(listOf("photos sheet"), tainted)
        assertEquals(ActivitySubject(ActivityItem.File("~/.receptor/out/photo-sheet-1.jpg")), marked.activitySubject)
        assertEquals("Made a contact sheet of 2 photos", marked.command.describe(marked)?.done)
    }

    @Test fun `subjects are sorted and distinct without reading photos`() = runTest {
        assertEquals(Exit.OK, phone.run("photos", "subjects"))
        assertEquals(ReadHarness.listPinnedFields("photos subjects"), phone.rows.first().keys.toList())
        assertEquals(listOf("""{"subject":"Cat"}""", """{"subject":"Dog"}"""), phone.rows.map { it.toString() })
        assertEquals(emptyList(), tainted)
    }

    @Test fun `folder photo access is checked again before saving a copy`() = runTest {
        assertEquals(Exit.OK, phone.run("photos", "get", "f_1", "--out", "copy.jpg"))
        assertEquals(setOf("copy.jpg"), phone.io.files.keys)
        shared = shared.withAccess("i1", "a", false)
        assertEquals(Reason.NOT_FOUND.exit, phone.run("photos", "get", "f_1"))
        assertContains(phone.error, "No photo with id f_1.")
        assertEquals(emptySet(), phone.io.files.keys)
        assertEquals(listOf("photos get"), tainted)
    }
}
