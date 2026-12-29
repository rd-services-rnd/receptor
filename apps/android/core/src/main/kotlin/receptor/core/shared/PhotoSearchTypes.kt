package receptor.core.shared

import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.sha256Hex
import java.util.Locale

enum class PhotoSearchSwitch(val key: String, val auditName: String) {
    SUBJECT("subject", "photo subject search"),
    TEXT("text", "photo text search"),
}

enum class PhotoIndexDeletion(val stored: String) {
    NONE(""), SUBJECT("subject"), TEXT("text"), ALL("all");

    val isPending: Boolean get() = this != NONE

    operator fun plus(other: PhotoIndexDeletion): PhotoIndexDeletion = when {
        this == NONE -> other
        other == NONE || this == other -> this
        else -> ALL
    }

    fun blocks(switch: PhotoSearchSwitch): Boolean = this == ALL || this == forSwitch(switch)

    fun blocks(requested: PhotoSearchSettings): Boolean =
        requested.isSubjectOn && blocks(PhotoSearchSwitch.SUBJECT) || requested.isTextOn && blocks(PhotoSearchSwitch.TEXT)

    companion object {
        fun forSwitch(switch: PhotoSearchSwitch): PhotoIndexDeletion = when (switch) {
            PhotoSearchSwitch.SUBJECT -> SUBJECT
            PhotoSearchSwitch.TEXT -> TEXT
        }

        fun forSwitchOff(switch: PhotoSearchSwitch, remaining: PhotoSearchSettings): PhotoIndexDeletion =
            if (remaining.isAnyOn) forSwitch(switch) else ALL

        fun parse(raw: String?, recordFailure: (String) -> Unit): PhotoIndexDeletion =
            entries.find { it.stored == raw.orEmpty() } ?: ALL.also { recordFailure("Invalid stored photo index deletion") }
    }
}

data class PhotoSearchSettings(val isSubjectOn: Boolean = false, val isTextOn: Boolean = false) {
    val isAnyOn: Boolean get() = isSubjectOn || isTextOn

    fun isOn(switch: PhotoSearchSwitch): Boolean = when (switch) {
        PhotoSearchSwitch.SUBJECT -> isSubjectOn
        PhotoSearchSwitch.TEXT -> isTextOn
    }

    fun toStatusLine(): String = PhotoSearchState(this).toStatusLine()

    fun dateOnlyNote(): String? {
        val (problem, action) = findDisabled(needsSubject = true, needsText = true) ?: return null
        return buildDateOnlyNote("$problem off", action)
    }

    fun findRefusal(needsSubject: Boolean, needsText: Boolean, ownerName: String): CommandFailure? {
        val (problem, action) = findDisabled(needsSubject, needsText) ?: return null
        return Reasons.fail(Reason.ABILITY_OFF, "Photo $problem off on this phone.", "$LOOK_THROUGH_SHEETS To search all of them, $ownerName can turn photo $action on in Receptor.")
    }

    private fun findDisabled(needsSubject: Boolean, needsText: Boolean): Pair<String, String>? {
        val isSubjectOff = needsSubject && !isSubjectOn
        val isTextOff = needsText && !isTextOn
        return when {
            isSubjectOff && isTextOff -> "subject and text search are" to "search"
            isSubjectOff -> "subject search is" to "subject search"
            isTextOff -> "text search is" to "text search"
            else -> null
        }
    }
}

private const val LOOK_THROUGH_SHEETS = "To see what's in recent ones, look through numbered sheets with --sheet."

private fun buildDateOnlyNote(problem: String, action: String? = null): String =
    "Note: $problem on this phone, so these are filtered by date only. " +
        LOOK_THROUGH_SHEETS +
        if (action == null) "" else " To search all of them, the owner can turn $action on in Receptor."

enum class PhotoSearchAvailability { READY, PREPARING, FAILED, UNAVAILABLE }

data class PhotoSearchState(
    val settings: PhotoSearchSettings = PhotoSearchSettings(),
    val subjectAvailability: PhotoSearchAvailability = PhotoSearchAvailability.READY,
    val textAvailability: PhotoSearchAvailability = PhotoSearchAvailability.READY,
) {
    fun availabilityOf(switch: PhotoSearchSwitch): PhotoSearchAvailability = when (switch) {
        PhotoSearchSwitch.SUBJECT -> subjectAvailability
        PhotoSearchSwitch.TEXT -> textAvailability
    }

    private val subjectUnavailable get() = subjectAvailability == PhotoSearchAvailability.UNAVAILABLE
    private val textUnavailable get() = textAvailability == PhotoSearchAvailability.UNAVAILABLE

    val effectiveSettings get() = PhotoSearchSettings(settings.isSubjectOn && !subjectUnavailable, settings.isTextOn && !textUnavailable)

    fun toStatusLine(): String {
        val effective = effectiveSettings
        return PhotoSearchSwitch.entries.joinToString(", ") {
            val status = when {
                !effective.isOn(it) -> "off"
                availabilityOf(it) == PhotoSearchAvailability.FAILED -> "download failed"
                else -> "on"
            }
            "photo ${it.key} search: $status"
        }
    }

    fun dateOnlyNote(): String? = when {
        subjectUnavailable && textUnavailable -> buildDateOnlyNote("subject and text search aren't available")
        subjectUnavailable && !settings.isTextOn -> buildDateOnlyNote("subject search isn't available and text search is off", "text search")
        textUnavailable && !settings.isSubjectOn -> buildDateOnlyNote("text search isn't available and subject search is off", "subject search")
        subjectUnavailable -> buildDateOnlyNote("subject search isn't available")
        textUnavailable -> buildDateOnlyNote("text search isn't available")
        else -> settings.dateOnlyNote()
    }

    fun findRefusal(needsSubject: Boolean, needsText: Boolean, ownerName: String): CommandFailure? {
        val unavailable = when {
            needsSubject && subjectUnavailable && needsText && textUnavailable -> "subject and text search aren't"
            needsSubject && subjectUnavailable -> "subject search isn't"
            needsText && textUnavailable -> "text search isn't"
            else -> null
        }
        if (unavailable != null) return Reasons.fail(Reason.UNAVAILABLE, "Photo $unavailable available on this phone.")
        settings.findRefusal(needsSubject, needsText, ownerName)?.let { return it }
        if (needsSubject && subjectAvailability == PhotoSearchAvailability.FAILED ||
            needsText && textAvailability == PhotoSearchAvailability.FAILED
        ) {
            return Reasons.fail(
                Reason.UNAVAILABLE,
                "This phone couldn't download what it needs for photo search.",
                "It will try again later.",
            )
        }
        val subjectPreparing = needsSubject && subjectAvailability != PhotoSearchAvailability.READY
        val textPreparing = needsText && textAvailability != PhotoSearchAvailability.READY
        val preparing = when {
            subjectPreparing && textPreparing -> "subject and text search are"
            subjectPreparing -> "subject search is"
            textPreparing -> "text search is"
            else -> return null
        }
        return Reasons.fail(Reason.UNAVAILABLE, "Photo $preparing still getting ready on this phone.", "Try again later.")
    }
}

object PhotoIdentity {
    private const val PREFIX = "f_"
    private const val DIGEST_CHARS = 12

    fun forFolderPhoto(itemId: String, relativePath: String): String =
        PREFIX + sha256Hex("$itemId\u0000$relativePath").take(DIGEST_CHARS)

    fun isFolderPhotoId(id: String): Boolean = id.startsWith(PREFIX)
}

data class PhotoLabel(val text: String, val confidence: Float)

sealed interface PhotoSource {
    data object Picked : PhotoSource
    data class Folder(val itemId: String, val relativePath: String, val agentPath: String) : PhotoSource
}

data class AccessiblePhoto(
    val id: String,
    val uri: String,
    val source: PhotoSource,
    val width: Int,
    val height: Int,
    val takenAtMs: Long?,
    val sizeBytes: Long?,
    val modifiedMs: Long?,
    val contentHash: String? = null,
    val documentKey: String? = null,
)

data class PhotoDiscoveryResult(
    val photos: List<AccessiblePhoto>,
    val unreadablePickedIds: Set<String> = emptySet(),
    val unreadableFolderIds: Set<String> = emptySet(),
) {
    val hasUnreadable: Boolean get() = unreadablePickedIds.isNotEmpty() || unreadableFolderIds.isNotEmpty()
}

fun SharedPhoto.toAccessiblePhoto(): AccessiblePhoto =
    AccessiblePhoto(id, uri, PhotoSource.Picked, width, height, takenAtMs, sizeBytes = null, modifiedMs = null)

data class IndexedPhoto(
    val id: String,
    val uri: String,
    val sizeBytes: Long?,
    val modifiedMs: Long?,
    val takenAtMs: Long?,
    val width: Int,
    val height: Int,
    val labels: List<PhotoLabel>?,
    val labellerVersion: Int,
    val recognizedText: String?,
    val textVersion: Int,
    val folderItemId: String? = null,
    val isUnreadable: Boolean = false,
    val contentHash: String? = null,
)

data class PhotoSearchCoverage(
    val searchedCount: Int,
    val totalCount: Int,
    val unreadablePhotoCount: Int = 0,
    val hasUnreadableFolder: Boolean = false,
) {
    val isEmpty: Boolean get() = totalCount == 0 && !hasUnreadableFolder
    val isComplete: Boolean get() = searchedCount + unreadablePhotoCount >= totalCount && !hasUnreadableFolder

    fun formatNotes(): List<String> = buildList {
        if (searchedCount + unreadablePhotoCount < totalCount) {
            add(String.format(Locale.US, "Note: %,d of %,d photos searched so far. $LOOK_THROUGH_SHEETS", searchedCount, totalCount))
        }
        if (unreadablePhotoCount == 1) add("Note: 1 photo couldn't be read.")
        else if (unreadablePhotoCount > 1) add(String.format(Locale.US, "Note: %,d photos couldn't be read.", unreadablePhotoCount))
        if (hasUnreadableFolder) add("Note: part of a shared folder couldn't be read, so some photos may be missing.")
    }
}

data class PhotoSearchHit(val photo: AccessiblePhoto, val matchedLabels: List<String> = emptyList(), val snippet: String? = null)

data class PhotoSearchRequest(
    val connectionId: String,
    val subject: String?,
    val text: String?,
    val sinceMs: Long?,
    val untilMs: Long?,
    val limit: Int,
)

data class PhotoSearchResult(val hits: List<PhotoSearchHit>, val coverage: PhotoSearchCoverage)

interface PhotoSearchStore {
    suspend fun buildSheet(request: PhotoSheetRequest): PhotoSheetResult? = null
    fun getState(): PhotoSearchState
    suspend fun ensureReady(needsSubject: Boolean, needsText: Boolean): PhotoSearchState = getState()
    fun listKnownSubjects(): List<String>
    suspend fun search(request: PhotoSearchRequest): PhotoSearchResult
    suspend fun findPhoto(id: String, connectionId: String): AccessiblePhoto?
    suspend fun render(photo: AccessiblePhoto, maxPx: Int): RenderedPhoto?
}
