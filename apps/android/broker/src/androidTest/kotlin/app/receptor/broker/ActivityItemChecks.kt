package app.receptor.broker

import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.provider.MediaStore.Images.Media
import app.receptor.broker.activity.items.ActivityItemOpener
import app.receptor.broker.activity.items.ActivityItemReader
import app.receptor.broker.activity.items.ActivityItemReading
import app.receptor.broker.activity.items.ActivityLinkActions
import app.receptor.broker.activity.items.ActivityReferences
import app.receptor.broker.activity.items.OpenResult
import app.receptor.broker.connection.InProcessBrokerTransport
import app.receptor.broker.storage.SqlOAuthStore
import receptor.core.activity.ActivityItem
import receptor.core.activity.ActivityLinkState
import receptor.core.activity.ActivitySubject
import receptor.core.activity.LinkEndCause
import receptor.core.audit.AuditAction
import receptor.core.auth.Connection
import receptor.core.files.FrontHome
import receptor.core.files.LinkKind
import receptor.core.shared.SharedPhoto
import receptor.server.files.BrokerFileLinks
import java.io.File

object ActivityItemChecks {
    private const val ACTOR = "item-test"
    private const val TTL_MS = 60_000L

    suspend fun verify(app: BrokerApp): Int {
        val store = SqlOAuthStore(app.db, app.sandboxes)
        val references = ActivityReferences(app.db)
        val home = File(app.filesDir, FrontHome.parse(ACTOR).home).apply { mkdirs() }
        val file = File(home, "note.txt").apply { writeText("hello") }
        store.putConnection(Connection(ACTOR, ACTOR, "Item test", "", app.ids.token(), 0, 0))
        fun createLink() = app.links.create(LinkKind.Known.SHARE, file.path, null, TTL_MS, true, 100, ACTOR)
        fun addEntry(linkId: String): Long {
            val entry = app.audit.record(ACTOR, AuditAction.CMD, "{}")
            references.add(entry, ActivitySubject(ActivityItem.File(file.path), linkId))
            return entry.seq
        }
        fun getEnd(seq: Long) = (ActivityLinkState.find(checkNotNull(references.findEntry(seq)?.link), app.clock.now()) as? ActivityLinkState.Ended)?.end?.cause
        try {
            val used = createLink()
            val usedEntry = addEntry(used.id)
            check(getEnd(usedEntry) == null)
            check(BrokerFileLinks(InProcessBrokerTransport(app)) { error(it) }.claimShare(used.token) != null)
            check(getEnd(usedEntry) == LinkEndCause.USED) { "A used link isn't marked used" }
            val sent = app.activity.lines(20).first { it.actor == ACTOR && it.sentence == app.getString(R.string.feed_file_sent, "note.txt") }
            check(references.findEntry(sent.seq)?.items == listOf(ActivityItem.File(file.path)))

            val ended = createLink()
            val endedEntry = addEntry(ended.id)
            check(ActivityLinkActions(app).end(checkNotNull(references.findEntry(endedEntry)?.link)))
            check(getEnd(endedEntry) == LinkEndCause.OWNER && app.links.findLive(ACTOR, ended.id) == null) { "The owner's end didn't end the link" }

            val reader = ActivityItemReader(app)
            check((reader.read(ActivityItem.File(file.path), ACTOR, withPicture = false) as ActivityItemReading.Found).title == "note.txt")
            check(reader.read(ActivityItem.File(file.path), "someone-else", withPicture = false) is ActivityItemReading.Missing) { "Another agent's file was shown" }
            check(file.delete())
            check(reader.read(ActivityItem.File(file.path), ACTOR, withPicture = false) is ActivityItemReading.Missing)

            store.deleteConnection(ACTOR)
            check(references.findEntry(usedEntry) == null) { "Items outlived the agent" }
        } finally {
            store.deleteConnection(ACTOR)
            home.deleteRecursively()
        }
        verifyPickedPhotoOpensAsACopy(app)
        return 5
    }

    private suspend fun verifyPickedPhotoOpensAsACopy(app: BrokerApp) {
        val resolver = app.contentResolver
        val values = ContentValues().apply { put(Media.DISPLAY_NAME, "beach.png"); put(Media.MIME_TYPE, "image/png") }
        val uri = checkNotNull(resolver.insert(Media.EXTERNAL_CONTENT_URI, values))
        val photo = SharedPhoto(app.ids.short(), uri.toString(), 4, 4, takenAtMs = null)
        try {
            resolver.openOutputStream(uri)!!.use { check(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)) }
            app.sharedFiles.owner.addPhotos(listOf(photo))
            val reading = ActivityItemReader(app).read(ActivityItem.SharedPhoto(photo.id, copyPath = ""), ACTOR, withPicture = false) as ActivityItemReading.Found
            val screen = LaunchRecorder(app)
            check(ActivityItemOpener(app).open(screen, checkNotNull(reading.opening)) == OpenResult.OPENED)
            val opened = checkNotNull(screen.launched?.data)
            check(opened.authority == "${app.packageName}.opened") { "A picked photo opened at an address gallery apps can't show" }
            val copy = resolver.openInputStream(opened)!!.use { it.readBytes() }
            check(copy.contentEquals(resolver.openInputStream(uri)!!.use { it.readBytes() })) { "The opened copy isn't the picked photo" }
            SqlOAuthStore(app.db, app.sandboxes).putConnection(Connection(ACTOR, ACTOR, "Item test", "", app.ids.token(), 0, 0))
            check(app.disconnect(ACTOR))
            check(runCatching { resolver.openInputStream(opened) }.isFailure) { "The opened copy outlived the agent" }
        } finally {
            app.sharedFiles.owner.removePhotos(setOf(photo.id))
            resolver.delete(uri, null, null)
        }
    }

    private class LaunchRecorder(base: Context) : ContextWrapper(base) {
        var launched: Intent? = null
            private set

        override fun startActivity(intent: Intent) {
            launched = intent
        }
    }
}
