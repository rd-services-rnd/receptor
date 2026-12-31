package app.receptor.broker.shared

import android.net.Uri
import app.receptor.broker.BrokerApp
import app.receptor.broker.notify.BrokerNotifications
import app.receptor.broker.notify.clearFileRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.auth.Connection
import receptor.core.connect.SignInCollection
import receptor.core.shared.FileRequest
import receptor.core.shared.PhotoIndexDeletion
import receptor.core.shared.PhotoSearchAvailability
import receptor.core.shared.PhotoSearchSettings
import receptor.core.shared.PhotoSearchState
import receptor.core.shared.PhotoSearchSwitch
import receptor.core.shared.PickedItem
import receptor.core.shared.SharedFiles
import receptor.core.shared.SharedItem
import receptor.core.shared.SharedPhoto

internal class SharedFilesOwner(
    private val app: BrokerApp,
    private val store: SharedFilesStore,
    private val picked: PickedUris,
    private val photoIndex: PhotoSearchIndex,
) {
    fun getPhotoSearchSettings(): PhotoSearchSettings = app.prefs.getPhotoSearchSettings()

    fun getPhotoSearchState(): PhotoSearchState = photoIndex.getState()

    fun hasPendingPhotoDeletion(): Boolean = photoIndex.hasPendingDeletion()

    fun refreshPhotoSearch() {
        val settings = getPhotoSearchSettings()
        for (switch in PhotoSearchSwitch.entries) {
            if (settings.isOn(switch)) photoIndex.prepareSwitch(switch, forceRetry = false)
        }
    }

    suspend fun setPhotoSearch(switch: PhotoSearchSwitch, isOn: Boolean): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        if (isOn && getPhotoSearchState().availabilityOf(switch) == PhotoSearchAvailability.UNAVAILABLE) return@withContext true
        app.auditedWrites.transaction {
            app.prefs.setPhotoSearch(switch, isOn)
            if (!isOn) app.prefs.addPendingPhotoIndexDeletion(PhotoIndexDeletion.forSwitchOff(switch, getPhotoSearchSettings()))
            record(if (isOn) AuditAction.PHOTOS_SEARCH_ON else AuditAction.PHOTOS_SEARCH_OFF, switch.auditName)
        }
        val ok = photoIndex.onSwitchChanged(switch, isOn)
        val pending = hasPendingPhotoDeletion()
        val enabled = getPhotoSearchState().effectiveSettings.isAnyOn
        if (isOn || pending) PhotoIndexJobService.scheduleSoon(app, enabled, pending)
        else PhotoIndexJobService.syncSchedule(app, enabled, pending)
        app.changed()
        ok
    }

    suspend fun clearPhotoIndex(): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        clearPhotoIndexWithAudit(
            recordPendingClear = {
                app.auditedWrites.transaction {
                    app.prefs.addPendingPhotoIndexDeletion(PhotoIndexDeletion.ALL)
                    record(AuditAction.PHOTOS_INDEX_CLEAR, "")
                }
            },
            clearIndex = photoIndex::clearAll,
            afterAttempt = {
                schedulePhotoIndexing()
                app.changed()
            },
        )
    }

    private fun schedulePhotoIndexing() {
        PhotoIndexJobService.scheduleSoon(app, getPhotoSearchState().effectiveSettings.isAnyOn, hasPendingPhotoDeletion())
    }

    fun photoIndexSizeBytes(): Long = photoIndex.indexSizeBytes()

    fun get(): SharedFiles = store.get()

    fun listOpenRequests(): List<FileRequest> = get().listOpenRequests(app.clock.now())

    fun findPicked(uri: Uri, isFolder: Boolean): PickedItem? = if (isFolder) picked.findFolder(uri) else picked.findFile(uri)

    fun listPickedPhotos(uris: List<Uri>): List<SharedPhoto> = uris.mapNotNull { picked.findPhoto(it, app.ids.short()) }

    fun forget(uris: Set<String>) = picked.release(uris - get().uris)

    fun releaseUnshared() = picked.releaseAllExcept(get().uris)

    fun addPhotos(photos: List<SharedPhoto>) {
        change({ it.withPhotos(photos) }) { change ->
            record(AuditAction.PHOTOS_SHARE_ON, (change.after.photos.size - change.before.photos.size).toString())
        }
        forget(photos.map { it.uri }.toSet())
    }

    fun removePhotos(ids: Set<String>) {
        change({ it.withoutPhotos(ids) }) { change ->
            record(AuditAction.PHOTOS_SHARE_OFF, (change.before.photos.size - change.after.photos.size).toString())
        }
    }

    fun addItem(item: PickedItem): SharedItem? {
        val id = app.ids.short()
        val change = change({ it.withItem(item, id, emptyList()) }) { change ->
            change.after.findItem(id)?.let { record(AuditAction.FILES_SHARE_ON, it.buildAuditDetail(SharedItem.PHONE_SCOPE)) }
        }
        forget(setOf(item.uri))
        return change.after.items.firstOrNull { it.uri == item.uri }
    }

    fun removeItem(item: SharedItem) {
        change({ it.withoutItem(item.id) }) { record(AuditAction.FILES_SHARE_OFF, item.buildAuditDetail(SharedItem.PHONE_SCOPE)) }
    }

    fun setAccess(item: SharedItem, agent: Connection, isShared: Boolean) {
        change({ it.withAccess(item.id, agent.id, isShared) }) {
            record(if (isShared) AuditAction.FILES_SHARE_ON else AuditAction.FILES_SHARE_OFF, item.buildAuditDetail(agent.name))
        }
    }

    fun approveAccess(item: SharedItem, agent: Connection) {
        val hasCollected = app.auth.connections().any { it.id == agent.id && SignInCollection.hasEverCollected(it) }
        if (hasCollected) return setAccess(item, agent, isShared = true)
        change({ it.withApprovedAccess(item.id, agent.id) }) { record(AuditAction.FILES_SHARE_APPROVED, item.buildAuditDetail(agent.name)) }
    }

    fun recordCollected(agent: Connection) {
        change({ it.withCollectedAccess(agent.id) }) { change ->
            change.before.listUncollectedItemsFor(agent.id).forEach { record(AuditAction.FILES_SHARE_ON, it.buildAuditDetail(agent.name)) }
        }
    }

    fun shareForRequest(item: PickedItem, request: FileRequest, agent: Connection) {
        val now = app.clock.now()
        val change = change({ if (it.isOpen(request, now)) it.withItemForRequest(item, app.ids.short(), request, now) else it }) { change ->
            change.after.items.firstOrNull { it.uri == item.uri }?.let { record(AuditAction.FILES_SHARE_ON, it.buildAuditDetail(agent.name)) }
        }
        forget(setOf(item.uri))
        if (change.before.isOpen(request, now)) BrokerNotifications.clearFileRequest(app, request.connectionId)
    }

    fun decline(request: FileRequest, agent: Connection) {
        val now = app.clock.now()
        val change = change({ if (it.isOpen(request, now)) it.withDecline(request.id, now) else it }) {
            app.audit.record(AuditActor.OWNER, AuditAction.FILES_REQUEST, agent.name, DECLINED)
        }
        if (change.before.isOpen(request, now)) BrokerNotifications.clearFileRequest(app, request.connectionId)
    }

    private fun SharedFiles.isOpen(request: FileRequest, nowMs: Long) = listOpenRequests(nowMs).any { it.id == request.id }

    private fun change(build: (SharedFiles) -> SharedFiles, record: (SharedFilesStore.Change) -> Unit): SharedFilesStore.Change {
        val change = store.change(build, record)
        picked.release(change.before.uris - change.after.uris)
        if (change.isChanged && getPhotoSearchSettings().isAnyOn) {
            app.sharedFiles.pruneRemovedInBackground()
            schedulePhotoIndexing()
        }
        app.changed()
        return change
    }

    private fun record(action: AuditAction, detail: String) = app.audit.record(AuditActor.OWNER, action, detail)

    companion object {
        const val DECLINED = "declined"
    }
}

internal suspend fun clearPhotoIndexWithAudit(
    recordPendingClear: () -> Unit,
    clearIndex: suspend () -> Boolean,
    afterAttempt: () -> Unit,
): Boolean {
    recordPendingClear()
    return try {
        clearIndex()
    } finally {
        afterAttempt()
    }
}
