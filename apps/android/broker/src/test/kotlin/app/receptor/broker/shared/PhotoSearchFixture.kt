package app.receptor.broker.shared

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.ReceptorJson
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.FakeIo
import receptor.core.cli.Reason
import receptor.core.shared.AccessiblePhoto
import receptor.core.shared.ContactSheetGrid
import receptor.core.shared.IndexedPhoto
import receptor.core.shared.PhotosSheet
import receptor.core.shared.PhotoDiscoveryResult
import receptor.core.shared.PhotoIdentity
import receptor.core.shared.PhotoIndexDeletion
import receptor.core.shared.PhotoLabel
import receptor.core.shared.PhotoSearchAvailability
import receptor.core.shared.PhotoSearchAvailability.READY
import receptor.core.shared.PhotoSearchSettings
import receptor.core.shared.PhotoSearchSwitch
import receptor.core.shared.PhotoSource
import receptor.core.shared.PhotosGet
import receptor.core.shared.PhotosSearch
import receptor.core.shared.PhotosSubjects
import receptor.core.shared.RenderedPhoto
import receptor.core.shared.SharedFiles
import receptor.core.shared.SharedItem
import java.time.ZoneOffset
import kotlin.test.assertEquals

internal abstract class PhotoSearchFixture {
    protected class Storage : PhotoIndexStorage {
        val rows = mutableMapOf<String, IndexedPhoto>()
        val failures = mutableListOf<String>()
        var corrupt = false
        var failDeletes = false
        var reads = 0

        override fun listRows() = withPhotoIndexRecovery(::clearAll, { failures.add(it) }) {
            reads++
            if (corrupt) throw SerializationException("Invalid stored labels")
            rows.toMap()
        }

        override fun saveRow(row: IndexedPhoto) { rows[row.id] = row }
        override fun deleteIds(ids: Set<String>) { rows.keys.removeAll(ids) }
        override fun clearAll() {
            check(!failDeletes)
            rows.clear()
            corrupt = false
        }

        override fun clearSwitchData(switch: PhotoSearchSwitch, otherSwitchOn: Boolean) {
            if (!otherSwitchOn) return clearAll()
            check(!failDeletes)
            rows.replaceAll { _, row ->
                when (switch) {
                    PhotoSearchSwitch.SUBJECT -> row.copy(labels = null, labellerVersion = 0)
                    PhotoSearchSwitch.TEXT -> row.copy(recognizedText = null, textVersion = 0)
                }
            }
        }

        override fun sizeBytes() = rows.size.toLong()
    }

    protected val folder = SharedItem("folder", "Pictures", true, "tree", listOf("a", "b"))
    protected var shared = SharedFiles(items = listOf(folder))
    protected var settings = PhotoSearchSettings(true, true)
    protected val storage = Storage()
    protected val calls = mutableListOf<String>()
    protected val analysisTimeoutsMs = mutableListOf<Long>()
    protected val hashCalls = mutableListOf<Pair<String, Long>>()
    protected var hashDurationMs = 0L
    protected var closeCount = 0
    protected var indexChanges = 0
    protected var nowMs = 0L
    protected var duringAnalysis: suspend () -> Unit = {}
    protected val clock = Clock { nowMs }

    protected fun photo(number: Int) = photo(number, folder)

    protected fun photo(number: Int, folder: SharedItem): AccessiblePhoto {
        val name = "$number.jpg"
        return AccessiblePhoto(PhotoIdentity.forFolderPhoto(folder.id, name), name,
            PhotoSource.Folder(folder.id, name, "${folder.agentPath}/$name"), 0, 0, null, 10, number * 1000L)
    }

    protected val first = photo(1)
    protected var photos = listOf(first)
    protected var unreadableFolders = emptySet<String>()
    protected val verified = mutableListOf<String>()
    protected var listAccessibleCalls = 0
    protected var discoveries = 0
    protected var walks = 0
    protected var failure: PhotoAnalysisOutcome? = null
    protected var captureMs: Long? = null
    private val discoverer = object : PhotoDiscoverer {
        override suspend fun findContentHash(photo: AccessiblePhoto, timeoutMs: Long): String {
            hashCalls += photo.id to timeoutMs
            nowMs += hashDurationMs
            return photo.uri
        }

        override suspend fun listAllPhotos(shared: SharedFiles): PhotoDiscoveryResult {
            discoveries++
            val visible = photos.filter { photo ->
                val source = photo.source
                source !is PhotoSource.Folder || shared.findItem(source.itemId)?.connectionIds?.isNotEmpty() == true
            }
            return PhotoDiscoveryResult(visible, unreadableFolderIds = unreadableFolders)
        }

        override suspend fun listAccessiblePhotos(shared: SharedFiles, connectionId: String): PhotoDiscoveryResult {
            listAccessibleCalls++
            return listAllPhotos(shared)
        }

        override suspend fun findPhoto(id: String, shared: SharedFiles, connectionId: String): AccessiblePhoto? {
            walks++
            return photos.find { it.id == id }
        }

        override suspend fun verifyFolderPhoto(uri: String, item: SharedItem, id: String): AccessiblePhoto? {
            verified += uri
            return photos.find { it.uri == uri && it.id == id && (it.source as? PhotoSource.Folder)?.itemId == item.id }
        }
    }
    protected val availability = mutableMapOf<PhotoSearchSwitch, PhotoSearchAvailability>()
    protected val prepared = mutableListOf<PhotoSearchSwitch>()
    protected val checked = mutableListOf<PhotoSearchSwitch>()
    protected val reset = mutableListOf<PhotoSearchSwitch>()
    private val analyzer = object : PhotoAnalyzer {
        override fun getAvailability(switch: PhotoSearchSwitch, isEnabled: Boolean) = availability[switch] ?: READY

        override fun prepare(switch: PhotoSearchSwitch, forceRetry: Boolean) {
            prepared += switch
        }

        override suspend fun ensureReady(switch: PhotoSearchSwitch): PhotoSearchAvailability {
            checked += switch
            return getAvailability(switch, true)
        }

        override fun resetSwitch(switch: PhotoSearchSwitch) {
            reset += switch
            availability.remove(switch)
        }

        override val labellerVersion = 1
        override val textVersion = 1

        override suspend fun analyze(photo: AccessiblePhoto, needLabels: Boolean, needText: Boolean, timeoutMs: Long): PhotoAnalysisOutcome {
            calls += photo.id
            analysisTimeoutsMs += timeoutMs
            duringAnalysis()
            failure?.let { return it }
            return PhotoAnalysisOutcome.Success(PhotoAnalysis(40, 30, photo.takenAtMs ?: captureMs ?: photo.modifiedMs, listOf(PhotoLabel("Cat", 0.9f)).takeIf { needLabels },
                "Your verification code is 482910".takeIf { needText }))
        }

        override fun close() { closeCount++ }
    }
    protected open fun createSurface(grid: ContactSheetGrid): SheetSurface = error("Unexpected contact sheet")

    protected var pendingDeletion = PhotoIndexDeletion.NONE
    protected val loggedFailures = mutableListOf<String>()
    protected val index = createIndex()

    protected fun createIndex(searchBudgetMs: Long = 5) = PhotoSearchIndex({ shared }, { settings }, { listOf("Cat") }, storage, discoverer, analyzer,
        { _, _ -> RenderedPhoto(byteArrayOf(1), 40, 30) }, clock,
        sheets = ContactSheetBuilder(::createSurface, clock, budgetMs = 5), searchBudgetMs = searchBudgetMs, recordEvent = {}, onIndexChanged = { indexChanges++ },
        getPendingDeletion = { pendingDeletion },
        addPendingDeletion = { pendingDeletion = pendingDeletion.plus(it) },
        clearPendingDeletion = { if (pendingDeletion == it) pendingDeletion = PhotoIndexDeletion.NONE },
        recordFailure = { loggedFailures += it },
    )

    protected val commands = CommandRegistry({}, { null }).apply {
        add(PhotosSubjects(index::listKnownSubjects))
        add(PhotosSearch(index, { ZoneOffset.UTC }, { "Owner" }) {})
        add(PhotosSheet(index) {})
        add(PhotosGet(index) {})
    }

    protected suspend fun runPhotos(vararg args: String, agent: String = "a", refusal: Reason? = null): FakeIo {
        val io = FakeIo(clock)
        val exit = commands.dispatch(listOf("photos", *args, "--json"), Caller(agent, "Agent", "grant"), io)
        assertEquals(refusal?.exit ?: Exit.OK, exit, io.err.toString())
        if (refusal != null) assertEquals(refusal.key, ReceptorJson.parseToJsonElement(io.err.toString()).jsonObject["error"]?.jsonPrimitive?.content)
        return io
    }

    protected fun FakeIo.ids() = out.lines().filter { it.isNotBlank() }.map {
        ReceptorJson.parseToJsonElement(it).jsonObject.getValue("id").jsonPrimitive.content
    }
}
