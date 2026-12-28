package app.receptor.broker.agents

import app.receptor.broker.BrokerLog
import app.receptor.broker.storage.Db
import receptor.core.Clock
import receptor.core.policy.ClosedAccess
import receptor.core.policy.PausedBy
import receptor.core.prefs.OwnerName
import receptor.core.prefs.StoredKey.Fixed

class Access(private val db: Db, private val clock: Clock) {
    fun isPaused() = parsePaused(db.find(Fixed.KILLED), BrokerLog::recordFailure)

    fun findPausedBy(): PausedBy? = PausedBy.find(isPaused(), db.find(Fixed.PAUSED_FROM))
    fun pausedAtMs(): Long = db.find(Fixed.PAUSED_AT)?.toLongOrNull() ?: 0

    fun pause(from: String) {
        db.save(Fixed.KILLED, PAUSED)
        db.save(Fixed.PAUSED_FROM, from)
        db.save(Fixed.PAUSED_AT, clock.now().toString())
    }

    fun resume() {
        db.save(Fixed.KILLED, ACTIVE)
        markOpened()
    }

    fun hasOwnerOpened(): Boolean = (db.find(Fixed.LAST_OPENED)?.toLongOrNull() ?: 0) != 0L
    fun markOpened() = db.save(Fixed.LAST_OPENED, clock.now().toString())

    fun closedReason(owner: String = OwnerName.DEFAULT): String? =
        ClosedAccess.findReason(isPaused(), hasOwnerOpened(), owner)

}

internal fun parsePaused(value: String?, recordFailure: (String) -> Unit): Boolean = when (value) {
    null, ACTIVE -> false
    PAUSED -> true
    else -> {
        recordFailure("Invalid stored pause state")
        true
    }
}

private const val PAUSED = "1"
private const val ACTIVE = "0"
