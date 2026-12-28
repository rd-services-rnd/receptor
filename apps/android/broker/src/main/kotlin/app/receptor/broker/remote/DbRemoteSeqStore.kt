package app.receptor.broker.remote

import app.receptor.broker.storage.Db
import receptor.core.prefs.StoredKey
import receptor.core.remote.StoredRemoteSeq

class DbRemoteSeqStore(
    private val db: Db,
    private val recordInputFailure: (String) -> Unit,
    private val sequenceKey: StoredKey = StoredKey.Fixed.REMOTE_SEQ,
) : RemoteSeqStore {
    override fun getLastApplied(): StoredRemoteSeq = StoredRemoteSeq.parse(db.find(sequenceKey), recordInputFailure)

    override fun saveLastAppliedSeq(seq: Long) = db.save(sequenceKey, StoredRemoteSeq.toStored(seq))
}
