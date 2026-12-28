package app.receptor.broker.shared

import app.receptor.broker.BrokerLog
import app.receptor.broker.storage.Db
import receptor.core.prefs.StoredKey
import receptor.core.shared.SharedFiles

internal class SharedFilesStore(getDb: () -> Db) {
    private val db by lazy(getDb)

    class Change(val before: SharedFiles, val after: SharedFiles) {
        val isChanged: Boolean get() = before != after
    }

    fun get(): SharedFiles = db.getSharedFiles()

    fun change(build: (SharedFiles) -> SharedFiles, record: (Change) -> Unit): Change = db.auditedWrites.transaction {
        val before = get()
        val change = Change(before, build(before))
        if (change.isChanged) {
            db.save(StoredKey.Fixed.SHARED_FILES, change.after.toStored())
            record(change)
        }
        change
    }
}

private fun Db.getSharedFiles(): SharedFiles = SharedFiles.parse(find(StoredKey.Fixed.SHARED_FILES), BrokerLog::recordFailure)

internal fun Db.removeFromSharedFiles(connectionId: String) {
    val shared = getSharedFiles()
    val remaining = shared.withoutConnection(connectionId)
    if (remaining != shared) save(StoredKey.Fixed.SHARED_FILES, remaining.toStored())
}
