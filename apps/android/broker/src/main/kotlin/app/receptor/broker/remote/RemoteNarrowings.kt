package app.receptor.broker.remote

import receptor.core.remote.NarrowResult
import receptor.core.remote.RelayNarrowKey
import receptor.core.remote.RelayPhoneId
import receptor.core.remote.RemoteNarrowing
import receptor.core.remote.RemoteNarrowingCheck
import receptor.core.remote.SignedNarrowing

class RemoteNarrowings(
    private val key: RelayNarrowKey,
    private val seqStore: RemoteSeqStore,
    private val doors: NarrowingDoors,
    private val recordFailure: (String) -> Unit,
) {
    @Synchronized
    fun verifyAndApply(phoneId: RelayPhoneId, signed: SignedNarrowing): NarrowResult =
        when (val verdict = RemoteNarrowingCheck.check(signed, phoneId, key, seqStore.getLastApplied())) {
            is RemoteNarrowingCheck.Verdict.Refuse -> {
                recordFailure(verdict.refusal.logEvent)
                NarrowResult.REFUSED
            }
            is RemoteNarrowingCheck.Verdict.Apply -> {
                seqStore.saveLastAppliedSeq(verdict.seq)
                applyThroughDoor(verdict.narrowing)
                NarrowResult.APPLIED
            }
        }

    private fun applyThroughDoor(narrowing: RemoteNarrowing) = when (narrowing) {
        RemoteNarrowing.Pause -> doors.pause(narrowing.kind.auditAction)
        is RemoteNarrowing.PauseAgent -> doors.pauseAgent(narrowing.ref, narrowing.kind.auditAction)
        is RemoteNarrowing.SignOut -> doors.signOut(narrowing.ref)
        is RemoteNarrowing.RevokeConnection -> doors.revoke(narrowing.ref, narrowing.kind.auditAction)
        RemoteNarrowing.DisconnectAll -> doors.disconnectAll(narrowing.kind.auditAction)
    }
}
