package receptor.core.shared

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.Exit
import receptor.core.activity.ActivityItem
import receptor.core.activity.ActivitySubject
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.Description
import receptor.core.cli.Opt
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.cli.SinceTime
import receptor.core.cli.Tier
import receptor.core.cli.UsageException
import receptor.core.items.EventClock
import receptor.core.items.ItemPage
import receptor.core.items.buildItem
import receptor.core.items.toTexts
import receptor.core.shared.ContactSheetLayout.MAX_SHEET_PHOTOS
import java.time.ZoneId

class RenderedPhoto(val jpeg: ByteArray, val width: Int, val height: Int)

class PhotosSearch(
    private val store: PhotoSearchStore,
    private val getZone: () -> ZoneId,
    private val getOwnerName: () -> String,
    private val markUntrusted: suspend (Call) -> Unit,
) : Command() {
    override val name = "photos search"
    override val summary = "Photos the owner shared with you, newest first"
    override val tier = Tier.READ
    override val listing = true
    override val options = listOf(
        Opt(SUBJECT, "WORD", "match a subject label"),
        Opt(TEXT, "WORDS", "match words in text"),
        Opt(SHEET, "PATH", "save a numbered contact sheet JPEG of up to $MAX_SHEET_PHOTOS results"),
        Opt(UNTIL, "TIME", "latest time"),
    )

    override fun describe(call: Call): Description {
        val count = call.extra[SHEET_COUNT_EXTRA]?.toIntOrNull() ?: return Description("List photos", done = "Listed photos")
        val photos = if (count == 1) "1 photo" else "$count photos"
        return Description("Make a photo contact sheet", done = "Listed photos with a contact sheet of $photos")
    }

    override suspend fun run(call: Call): Int {
        val sheetPath = call.args.opt(SHEET)?.let { ContactSheetLayout.validateOutputPath(it, SHEET) }
        val outputPath = call.outputPath
        if (sheetPath != null && outputPath != null && ContactSheetLayout.isSameResolvedPath(sheetPath, outputPath, call.io.home, call.io.cwd)) {
            throw UsageException("--sheet and --out need different file paths")
        }
        val zone = getZone()
        val subject = call.args.opt(SUBJECT)
        val text = call.args.opt(TEXT)
        val sinceMs = findTime(call, SINCE, zone)
        val untilMs = findTime(call, UNTIL, zone)
        val ownerName = getOwnerName()
        val needsSubject = subject != null
        val needsText = text != null
        val initial = store.getState()
        val refusal = initial.findRefusal(needsSubject, needsText, ownerName)
        if (refusal != null) {
            val enabled = initial.effectiveSettings
            if (needsSubject && !enabled.isSubjectOn || needsText && !enabled.isTextOn) throw refusal
            store.ensureReady(needsSubject, needsText).findRefusal(needsSubject, needsText, ownerName)?.let { throw it }
        }
        subject?.let { PhotoSubjects.requireKnown(it, store.listKnownSubjects()) }
        text?.let { PhotoTextSearch.parseQueryTerms(it) }
        lateinit var result: PhotoSearchResult
        val page = ItemPage.read(call) { fetchLimit ->
            store.search(PhotoSearchRequest(call.caller.connectionId, subject, text, sinceMs, untilMs, fetchLimit)).also { result = it }.hits
        }
        markUntrusted(call)
        val ids = if (sheetPath == null) emptyList() else page.items.take(MAX_SHEET_PHOTOS).map { it.photo.id }
        val notes = mutableListOf<String>()
        if (sheetPath != null && ids.isNotEmpty()) {
            val sheet = store.requireSheet(PhotoSheetRequest(call.caller.connectionId, ids, adaptiveColumns = false))
            val path = call.writeSheet(sheetPath, sheet)
            notes += "Note: contact sheet saved to $path (${sheet.width}x${sheet.height}, ${sheet.jpeg.size} bytes)."
            if (ids.size == MAX_SHEET_PHOTOS && result.hits.size > MAX_SHEET_PHOTOS) {
                notes += "Note: contact sheet shows the first $MAX_SHEET_PHOTOS photos."
            }
            notes += formatSheetNotes(sheet.unopened, sheet.timedOutCount)
        } else if (sheetPath != null) {
            notes += "Note: no photos matched, so no contact sheet was saved."
        }
        val isPartial = !result.coverage.isComplete || result.coverage.unreadablePhotoCount > 0
        val empty = if (isPartial) "(no matches in the photos searched so far)" else "(none among the photos $ownerName shared with Receptor)"
        page.emitIndexed(call, empty) { index, hit ->
            buildRecord(hit, zone, if (index < ids.size) index + 1 else null)
        }
        for (note in notes) call.err(note)
        val isNothingShared = sinceMs == null && untilMs == null && result.coverage.isEmpty
        if (isNothingShared) call.err("Note: $ownerName hasn't shared any photos with Receptor yet. ${FileReachText.ASK_HINT}")
        else if (subject == null && text == null && sheetPath == null) initial.dateOnlyNote()?.let { call.err(it) }
        for (note in result.coverage.formatNotes()) call.err(note)
        return Exit.OK
    }

    private fun findTime(call: Call, option: String, zone: ZoneId): Long? =
        call.args.opt(option)?.let { SinceTime.parse(it, call.recordInputFailure).toInstant(call.io.clock::now) { zone }.toEpochMilli() }

    private fun buildRecord(hit: PhotoSearchHit, zone: ZoneId, number: Int?): JsonObject {
        val photo = hit.photo
        return buildItem(
            "id" to JsonPrimitive(photo.id),
            "time" to photo.takenAtMs?.let { JsonPrimitive(EventClock.format(it, zone)) },
            "width" to JsonPrimitive(photo.width),
            "height" to JsonPrimitive(photo.height),
            "kind" to JsonPrimitive("photo"),
            "path" to (photo.source as? PhotoSource.Folder)?.let { JsonPrimitive(it.agentPath) },
            "labels" to hit.matchedLabels.takeIf { it.isNotEmpty() }?.let(::toTexts),
            "snippet" to hit.snippet?.let(::JsonPrimitive),
            "number" to number?.let(::JsonPrimitive),
        )
    }

    private companion object {
        val SUBJECT = PhotoSearchSwitch.SUBJECT.key
        val TEXT = PhotoSearchSwitch.TEXT.key
        const val SHEET = "sheet"
        const val SINCE = "since"
        const val UNTIL = "until"
    }
}

class PhotosSubjects(private val listSubjects: () -> List<String>) : Command() {
    override val name = "photos subjects"
    override val summary = "Subjects this phone can search for in photos"
    override val tier = Tier.METADATA
    override val listing = false

    override suspend fun run(call: Call): Int {
        call.emitList(listSubjects().distinct().sorted().map { buildItem("subject" to JsonPrimitive(it)) })
        return Exit.OK
    }
}

class PhotosGet(
    private val store: PhotoSearchStore,
    private val markUntrusted: suspend (Call) -> Unit,
) : Command() {
    override val name = "photos get"
    override val usage = "<id>"
    override val summary = "Save one photo to a file you can view"
    override val tier = Tier.READ
    override val details = "The copy is a JPEG of at most $MAX_PX pixels a side, without its location."
    override val options = listOf(Opt("out", "PATH", "where to save it (default ~/.receptor/out/photo-<id>.jpg)"))

    override fun describe(call: Call) = Description("Read a photo", done = "Read a photo")

    override suspend fun run(call: Call): Int {
        val id = call.args.positionals.singleOrNull() ?: throw UsageException("give one id")
        val photo = store.findPhoto(id, call.caller.connectionId) ?: throw Reasons.fail(Reason.NOT_FOUND, "No photo with id $id.", "Find ids with receptor photos search.")
        val copy = store.render(photo, MAX_PX) ?: throw Reasons.fail(Reason.FAILED, "Couldn't open photo $id.", "It may have been deleted from the phone.")
        markUntrusted(call)
        val path = call.io.writeFile(call.outputPath ?: "~/.receptor/out/photo-$id.jpg", copy.jpeg)
        call.activitySubject = ActivitySubject(ActivityItem.SharedPhoto(id, path))
        call.emit(buildItem(
            "id" to JsonPrimitive(id), "path" to JsonPrimitive(path), "width" to JsonPrimitive(copy.width),
            "height" to JsonPrimitive(copy.height), "size_bytes" to JsonPrimitive(copy.jpeg.size),
        ))
        return Exit.OK
    }

    private companion object {
        const val MAX_PX = 2048
    }
}
