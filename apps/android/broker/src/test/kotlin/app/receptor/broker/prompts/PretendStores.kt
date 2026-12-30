package app.receptor.broker.prompts

import receptor.core.abilities.AbilityId
import receptor.core.abilities.PermissionRequest
import receptor.core.abilities.PermissionRequestDecision
import receptor.core.abilities.PermissionRequestLog
import receptor.core.abilities.PermissionRequests
import receptor.core.apps.UsageAppKind
import receptor.core.apps.UsageEvent
import receptor.core.apps.UsageRecord
import receptor.core.cli.Call
import receptor.core.shared.AccessiblePhoto
import receptor.core.shared.FileRequest
import receptor.core.shared.FileRequestDecision
import receptor.core.shared.FileRequests
import receptor.core.shared.PhotoSearchCoverage
import receptor.core.shared.PhotoSearchHit
import receptor.core.shared.PhotoSearchRequest
import receptor.core.shared.PhotoSearchResult
import receptor.core.shared.PhotoSearchStore
import receptor.core.shared.PhotoSheetEntry
import receptor.core.shared.PhotoSheetRequest
import receptor.core.shared.PhotoSheetResult
import receptor.core.shared.PhotoSource
import receptor.core.shared.RenderedPhoto
import receptor.core.shared.RequestWords

internal class PretendPhotos(private val setup: PretendSetup, takenAtMs: Long) : PhotoSearchStore {
    var hasPhotos = setup.sharesPhotos
    private val photo = AccessiblePhoto(ID, "image", PhotoSource.Folder("camera", "$ID.jpg", "shared/Camera/$ID.jpg"), 4032, 3024, takenAtMs, null, null)

    override fun getState() = setup.photoSearch
    override fun listKnownSubjects() = listOf("Cat", "Dog", "Pet")
    override suspend fun search(request: PhotoSearchRequest) =
        PhotoSearchResult(
            if (hasPhotos) List(request.limit) { PhotoSearchHit(photo, listOfNotNull(request.subject?.let { LABEL })) } else emptyList(),
            if (request.subject == null && setup.sharesPhotos) PhotoSearchCoverage(PretendSetup.TOTAL_PHOTOS, PretendSetup.TOTAL_PHOTOS) else setup.coverage,
        )

    override suspend fun findPhoto(id: String, connectionId: String) = photo
    override suspend fun render(photo: AccessiblePhoto, maxPx: Int) = RenderedPhoto(ByteArray(PICTURE_BYTES), 2048, 1536)
    override suspend fun buildSheet(request: PhotoSheetRequest) =
        PhotoSheetResult(ByteArray(PICTURE_BYTES), 1206, 906, request.photoIds.mapIndexed { index, id -> PhotoSheetEntry(index + 1, id) }, emptyList(), 0)

    companion object {
        const val ID = "{id}"
        const val LABEL = "{label}"
        private const val PICTURE_BYTES = 412_385
    }
}

internal class PretendFileRequests : FileRequests {
    override val ownerName = PretendRequests.OWNER
    override fun findAbilityRefusal(call: Call) = null
    override fun decide(request: FileRequest) = FileRequestDecision.Ask
    override fun showToOwner(request: FileRequest, agentName: String) = Unit
}

internal class PretendUsage(private val events: List<UsageEvent>) : UsageRecord {
    override fun requireAccess() = Unit
    override fun listEvents(fromMs: Long, untilMs: Long) = events
    override fun toAppKind(packageName: String) = UsageAppKind.APP
    override fun toAppName(packageName: String) = packageName
}

internal class PretendRequests(private val setup: PretendSetup, private val nowMs: Long) : PermissionRequests {
    override val ownerName = OWNER
    override fun isOnThisPhone(ability: AbilityId) = true
    override fun canUse(connectionId: String, ability: AbilityId) = ability in setup.on
    override fun showToOwner(request: PermissionRequest, agentName: String) = Unit
    override fun decide(wanted: PermissionRequest): PermissionRequestDecision {
        val declined = PermissionRequest.build("declined", wanted.connectionId, setup.declined, RequestWords.parse("to answer you", ""), nowMs)
        val log = if (setup.declined.isEmpty()) PermissionRequestLog() else PermissionRequestLog(listOf(declined)).withAnswer(declined.id, setup.declined, nowMs)
        return log.decide(wanted, nowMs)
    }

    companion object {
        const val OWNER = "Sam"
    }
}
