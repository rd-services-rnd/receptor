package app.receptor.broker.remote

import receptor.core.remote.StoredRemoteSeq

interface RemoteSeqStore {
    fun getLastApplied(): StoredRemoteSeq

    fun saveLastAppliedSeq(seq: Long)
}
