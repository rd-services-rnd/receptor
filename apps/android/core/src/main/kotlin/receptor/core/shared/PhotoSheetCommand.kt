package receptor.core.shared

import kotlinx.serialization.json.JsonArray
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
import receptor.core.cli.Tier
import receptor.core.cli.UsageException
import receptor.core.items.buildItem
import receptor.core.shared.ContactSheetLayout.MAX_SHEET_PHOTOS
import receptor.core.shared.ContactSheetLayout.MIN_SHEET_PHOTOS

internal const val SHEET_COUNT_EXTRA = "photo_sheet_count"

internal fun describeSheet(count: Int?): String = when (count) {
    null -> "Made a photo contact sheet"
    1 -> "Made a contact sheet of 1 photo"
    else -> "Made a contact sheet of $count photos"
}

internal fun formatSheetNotes(unopened: List<PhotoSheetEntry>, timedOutCount: Int): List<String> = buildList {
    if (unopened.isNotEmpty()) {
        val missing = unopened.joinToString(", ") { "#${it.number} (${it.id})" }
        add("Note: couldn't open for the sheet: $missing.")
    }
    if (timedOutCount == 1) add("Note: contact sheet stopped early; 1 photo missing.")
    if (timedOutCount > 1) add("Note: contact sheet stopped early; $timedOutCount photos missing.")
}

internal suspend fun PhotoSearchStore.requireSheet(request: PhotoSheetRequest): PhotoSheetResult =
    buildSheet(request) ?: throw Reasons.fail(Reason.FAILED, "Couldn't build the contact sheet.")

internal suspend fun Call.writeSheet(path: String, sheet: PhotoSheetResult): String {
    val writtenPath = io.writeFile(path, sheet.jpeg)
    activitySubject = ActivitySubject(ActivityItem.File(writtenPath))
    extra[SHEET_COUNT_EXTRA] = sheet.drawnCount.toString()
    return writtenPath
}

class PhotosSheet(
    private val store: PhotoSearchStore,
    private val markUntrusted: suspend (Call) -> Unit,
) : Command() {
    override val name = "photos sheet"
    override val usage = "<id> <id>..."
    override val summary = "Save a numbered contact sheet JPEG of $MIN_SHEET_PHOTOS to $MAX_SHEET_PHOTOS photos"
    override val tier = Tier.READ
    override val details = "Each thumbnail fits inside a square cell without cropping and keeps no location or other metadata."
    override val options = listOf(Opt("out", "PATH", "where to save it (default ~/.receptor/out/photo-sheet-<time>.jpg)"))

    override fun describe(call: Call) =
        Description("Make a photo contact sheet", done = describeSheet(call.extra[SHEET_COUNT_EXTRA]?.toIntOrNull()))

    override suspend fun run(call: Call): Int {
        val ids = call.args.positionals
        if (ids.size < MIN_SHEET_PHOTOS) throw UsageException("give between $MIN_SHEET_PHOTOS and $MAX_SHEET_PHOTOS photo ids")
        if (ids.size > MAX_SHEET_PHOTOS) throw UsageException("give at most $MAX_SHEET_PHOTOS photo ids")
        val outPath = call.outputPath?.let { ContactSheetLayout.validateOutputPath(it, "out") }
            ?: "~/.receptor/out/photo-sheet-${call.io.clock.now() / 1000}.jpg"
        val sheet = store.requireSheet(PhotoSheetRequest(call.caller.connectionId, ids, adaptiveColumns = true))
        if (sheet.drawnCount == 0 && sheet.timedOutCount == 0) {
            throw Reasons.fail(Reason.NOT_FOUND, "Couldn't open any of those photos.", "Find ids with receptor photos search.")
        }
        markUntrusted(call)
        val writtenPath = call.writeSheet(outPath, sheet)
        call.emit(buildItem(
            "path" to JsonPrimitive(writtenPath),
            "width" to JsonPrimitive(sheet.width),
            "height" to JsonPrimitive(sheet.height),
            "size_bytes" to JsonPrimitive(sheet.jpeg.size),
            "photos" to JsonArray(sheet.entries.map { entry ->
                buildItem(
                    "number" to JsonPrimitive(entry.number),
                    "id" to JsonPrimitive(entry.id),
                    "missing" to JsonPrimitive(true).takeIf { entry.isMissing },
                )
            }),
        ))
        for (note in formatSheetNotes(sheet.unopened, sheet.timedOutCount)) call.err(note)
        return Exit.OK
    }
}
