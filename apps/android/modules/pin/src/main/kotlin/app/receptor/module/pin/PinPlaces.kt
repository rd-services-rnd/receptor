package app.receptor.module.pin

import receptor.core.Clock
import receptor.core.Ids
import receptor.core.modules.pin.PinLimits

internal class PinPlaces(private val clock: Clock, private val ids: Ids) {
    private class Entry(val target: String, val record: PinRecord, val expiresAtMs: Long)

    private val entries = LinkedHashMap<String, Entry>()

    @Synchronized
    fun issue(target: String, record: PinRecord): String {
        val nowMs = clock.now()
        entries.values.removeAll { it.expiresAtMs <= nowMs }
        if (entries.size >= MAX_PENDING) entries.remove(entries.keys.first())
        val token = ids.token()
        check(entries.putIfAbsent(token, Entry(target, record, nowMs + PinLimits.PLACE_TTL_MS)) == null)
        return token
    }

    @Synchronized
    fun <T> consume(token: String, release: (String, PinRecord) -> T?): T? {
        val entry = entries.remove(token)?.takeIf { clock.now() < it.expiresAtMs } ?: return null
        return release(entry.target, entry.record)
    }

    @Synchronized
    fun delete(target: String) {
        entries.values.removeAll { it.target == target }
    }

    @Synchronized
    fun clear() = entries.clear()

    companion object {
        private const val MAX_PENDING = 64
    }
}
