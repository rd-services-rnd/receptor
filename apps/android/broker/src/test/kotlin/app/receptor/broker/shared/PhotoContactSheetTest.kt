package app.receptor.broker.shared

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.commands.InProcessIo
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import receptor.core.Exit
import receptor.core.activity.ActivityItem
import receptor.core.activity.ActivitySubject
import receptor.core.abilities.AbilityId
import receptor.core.cli.Caller
import receptor.core.cli.FakeIo
import receptor.core.cli.Reason
import receptor.core.features.Features
import receptor.core.shared.AccessiblePhoto
import receptor.core.shared.ContactSheetGrid
import receptor.core.shared.PhotoSearchSettings
import receptor.core.shared.PhotoSource
import receptor.core.shared.SharedPhoto
import receptor.core.shared.SheetCell
import receptor.core.shared.toAccessiblePhoto
import receptor.shell.ShellFolders
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class PhotoContactSheetTest : PhotoSearchFixture() {
    private val caller = Caller("a", "Agent", "grant")
    private val second = photo(2)
    private val decoded = mutableListOf<String>()
    private val decodeTimeoutsMs = mutableListOf<Long>()
    private val drawn = mutableListOf<Int>()
    private val empty = mutableListOf<Int>()
    private var unreadable: String? = null
    private var afterDraw: suspend () -> Unit = {}
    private var closed = false
    private var encoded = false

    init {
        photos = listOf(first, second)
    }

    override fun createSurface(grid: ContactSheetGrid) = object : SheetSurface {
        override suspend fun decodeAndDraw(cell: SheetCell, photo: AccessiblePhoto, timeoutMs: Long): Boolean {
            decoded += photo.id
            decodeTimeoutsMs += timeoutMs
            if (photo.id == unreadable) return false
            drawn += cell.number
            afterDraw()
            return true
        }

        override fun drawEmpty(cell: SheetCell) {
            empty += cell.number
        }

        override fun encodeJpeg(): ByteArray {
            encoded = true
            return byteArrayOf(1, 2)
        }

        override fun close() {
            closed = true
        }
    }

    @Test fun selectedFolderPhotosAreDiscoveredOnceWithBothSearchesOff() = runBlocking {
        settings = PhotoSearchSettings(false, false)
        photos = (1..48).map(::photo)
        val ids = photos.map { it.id }
        runPhotos("sheet", *ids.toTypedArray())
        assertEquals(1, listAccessibleCalls)
        assertEquals(0, walks)
        assertEquals(ids, decoded)
        assertEquals((1..48).toList(), drawn)
    }

    @Test fun searchAndSheetDiscoverFolderPhotosAtMostTwiceWithBothSearchesOff() = runBlocking {
        settings = PhotoSearchSettings(false, false)
        photos = (1..48).map(::photo)
        runPhotos("search", "--sheet", "sheet.jpg", "--limit", "48")
        assertTrue(listAccessibleCalls <= 2)
        assertEquals(0, walks)
        assertEquals(photos.reversed().map { it.id }, decoded)
        assertEquals((1..48).toList(), drawn)
    }

    @Test fun removingFolderAccessAfterTheFirstPhotoSkipsTheSecondDecode() = runBlocking {
        settings = PhotoSearchSettings(false, false)
        afterDraw = { shared = shared.withAccess(folder.id, "a", false) }
        val io = runPhotos("sheet", first.id, second.id)
        assertEquals(listOf(first.id), decoded)
        assertEquals(listOf(1), drawn)
        assertEquals(listOf(2), empty)
        assertEquals("Note: couldn't open for the sheet: #2 (${second.id}).\n", io.err.toString())
        assertContains(io.out.toString(), """{"number":2,"id":"${second.id}","missing":true}""")
        assertTrue(closed)
    }

    @Test fun unreadablePhotosKeepTheirPlaceAndLaterNumbers() = runBlocking {
        unreadable = second.id
        val io = runPhotos("search", "--sheet", "sheet.jpg")
        assertEquals(listOf(second.id, first.id), decoded)
        assertEquals(listOf(1), empty)
        assertEquals(listOf(2), drawn)
        assertContains(io.err.toString(), "Note: couldn't open for the sheet: #1 (${second.id}).")
        assertContains(io.out.lines().first(), """"number":1""")
        assertContains(io.out.lines()[1], """"number":2""")
    }

    @Test fun noReadableSelectionWritesNothing() = runBlocking {
        photos = emptyList()
        val io = runPhotos("sheet", first.id, second.id, refusal = Reason.NOT_FOUND)
        assertTrue(io.files.isEmpty())
        assertTrue(closed)
    }

    @Test fun aFullSheetUsesOnlyTheFirstFortyEightDisplayedPhotos() = runBlocking {
        photos = (1..50).map(::photo)
        for (limit in listOf(48, 50)) {
            decoded.clear()
            val io = runPhotos("search", "--sheet", "sheet.jpg", "--limit", limit.toString())
            assertEquals((50 downTo 3).map { photo(it).id }, decoded)
            assertEquals(limit, io.ids().size)
            assertEquals(1, io.err.lines().count { it == "Note: contact sheet shows the first 48 photos." })
            assertEquals(listOf<Byte>(1, 2), io.files.getValue("sheet.jpg").toList())
        }
    }

    @Test fun invalidPathsStopBeforeDecodingAndWorkspaceBoundariesApply() = runBlocking {
        for (path in listOf("", " ", "dir/")) {
            assertEquals(Exit.USAGE, commands.dispatch(listOf("photos", "search", "--sheet", path), caller, FakeIo(clock)))
            assertEquals(Exit.USAGE, commands.dispatch(listOf("photos", "sheet", first.id, second.id, "--out", path), caller, FakeIo(clock)))
        }
        assertTrue(decoded.isEmpty())
        val base = Files.createTempDirectory("photo-sheet").toFile()
        try {
            val folders = ShellFolders(base.resolve("home").apply { mkdir() }, base.resolve("tmp").apply { mkdir() })
            val output = ByteArrayOutputStream()
            val io = InProcessIo(output, null, folders, clock) {}
            val outside = base.resolve("outside.jpg")
            val exit = commands.dispatch(listOf("photos", "search", "--sheet", outside.absolutePath), caller, io)
            assertEquals(Exit.DENIED, exit)
            assertContains(output.toString(), "is outside your home")
            assertFalse(outside.exists())
        } finally {
            base.deleteRecursively()
        }
    }

    @Test fun eachDecodeGetsTheRemainingSheetBudget() = runBlocking {
        afterDraw = { nowMs += 2 }
        runPhotos("sheet", first.id, second.id)
        assertEquals(listOf(5L, 3L), decodeTimeoutsMs)
    }

    @Test fun reachingTheBudgetSavesThePartialSheetAndCountsRemainingPhotos() = runBlocking {
        afterDraw = { nowMs = 5 }
        val io = runPhotos("sheet", first.id, second.id, first.id, "--out", "partial.jpg")
        assertEquals(listOf(first.id), decoded)
        assertEquals(listOf(2, 3), empty)
        assertEquals("Note: contact sheet stopped early; 2 photos missing.\n", io.err.toString())
        assertEquals(listOf<Byte>(1, 2), io.files.getValue("partial.jpg").toList())
        assertContains(io.out.toString(), """{"number":3,"id":"${first.id}","missing":true}""")
    }

    @Test fun cancellationClosesTheSheetWithoutAnotherDecodeOrWrite() = runBlocking {
        afterDraw = { currentCoroutineContext().cancel() }
        val io = FakeIo(clock)
        val job = launch { commands.dispatch(listOf("photos", "sheet", first.id, second.id), caller, io) }
        job.join()
        assertTrue(job.isCancelled)
        assertEquals(listOf(first.id), decoded)
        assertTrue(closed)
        assertFalse(encoded)
        assertTrue(io.files.isEmpty())
    }

    @Test fun eachCommandReportsOneActivityDescriptionAndRequiresFiles() = runBlocking {
        val descriptions = mutableListOf<String>()
        for ((args, path) in listOf(
            listOf("sheet", first.id, second.id) to "~/.receptor/out/photo-sheet-0.jpg",
            listOf("search", "--sheet", "sheet.jpg") to "sheet.jpg",
        )) {
            val exit = commands.dispatch(listOf("photos") + args, caller, FakeIo(clock)) { call, _, _ ->
                assertEquals(AbilityId.FILES, Abilities.of(call, Features.BASE)?.id)
                assertEquals(ActivitySubject(ActivityItem.File(path)), call.activitySubject)
                descriptions += requireNotNull(call.command.describe(call)?.done)
            }
            assertEquals(Exit.OK, exit)
        }
        assertEquals(listOf("Made a contact sheet of 2 photos", "Listed photos with a contact sheet of 2 photos"), descriptions)
    }

    @Test fun searchesWithoutASavedSheetHaveNoActivitySubject() = runBlocking {
        for (args in listOf(emptyList(), listOf("--sheet", "empty.jpg"))) {
            if (args.isNotEmpty()) photos = emptyList()
            val exit = commands.dispatch(listOf("photos", "search") + args, caller, FakeIo(clock)) { call, _, _ ->
                assertEquals(null, call.activitySubject)
            }
            assertEquals(Exit.OK, exit)
        }
    }

    @Test fun overlappingSharesUseDocumentKeysWithoutHashing() = runTest {
        val child = folder.copy(id = "child", name = "Camera", uri = "child")
        shared = shared.copy(items = listOf(folder, child))
        val parentPhoto = first.copy(documentKey = "document")
        val childPhoto = second.copy(source = PhotoSource.Folder(child.id, "1.jpg", "shared/Camera/1.jpg"), documentKey = "document")
        photos = listOf(parentPhoto, childPhoto)
        assertEquals(listOf(first.id), runPhotos("search", "--subject", "Cat").ids())
        runPhotos("sheet", first.id, second.id)
        assertEquals(listOf(first.id, second.id), decoded)
        assertFalse(index.indexInBackground { true })
        index.pruneRemoved()
        assertEquals(setOf(first.id, second.id), storage.rows.keys)
        assertTrue(hashCalls.isEmpty())
    }

    @Test fun sheetsSkipHashingEvenForUnresolvedSizeCollisions() = runBlocking {
        val pick = SharedPhoto("p", "picked", 40, 30, 1000)
        shared = shared.copy(photos = listOf(pick))
        photos = listOf(first, pick.toAccessiblePhoto().copy(sizeBytes = 10))
        runPhotos("sheet", first.id, pick.id)
        assertEquals(listOf(first.id, pick.id), decoded)
        assertTrue(hashCalls.isEmpty())
    }
}
