package receptor.core.apps

internal class PhoneUse(val stretches: List<Stretch>, val unlocks: List<Unlock>) {
    class Stretch(val packageName: String, val fromMs: Long, val untilMs: Long) {
        fun countMsBetween(startMs: Long, endMs: Long): Long = (minOf(untilMs, endMs) - maxOf(fromMs, startMs)).coerceAtLeast(0)
    }

    class Unlock(val atMs: Long, val opened: List<String>, val endedAtMs: Long?) {
        val isQuickCheck: Boolean get() = endedAtMs != null && endedAtMs - atMs <= QUICK_CHECK_MS

        fun findFirstApp(toAppKind: (String) -> UsageAppKind): String? =
            opened.firstOrNull { toAppKind(it) != UsageAppKind.HOME_SCREEN }?.takeIf { toAppKind(it) == UsageAppKind.APP }
    }

    companion object {
        const val QUICK_CHECK_MS = 60_000L

        fun read(events: List<UsageEvent>, nowMs: Long): PhoneUse = Reading().apply { events.forEach(::add) }.finish(nowMs)
    }

    private class Front(val packageName: String, val sinceMs: Long)

    private class Reading {
        private val stretches = mutableListOf<Stretch>()
        private val unlocks = mutableListOf<Unlock>()
        private val opened = mutableListOf<String>()
        private var front: Front? = null
        private var unlockedAtMs: Long? = null
        private var lastAtMs = 0L

        fun add(event: UsageEvent) {
            when (event.kind) {
                UsageEventKind.APP_OPENED -> event.packageName?.let { open(it, event.atMs) }
                UsageEventKind.APP_LEFT -> if (front?.packageName == event.packageName) leaveFront(event.atMs)
                UsageEventKind.UNLOCKED -> unlock(event.atMs)
                UsageEventKind.SCREEN_OFF, UsageEventKind.LOCKED, UsageEventKind.SHUT_DOWN -> stop(event.atMs)
                UsageEventKind.STARTED_UP -> stop(lastAtMs)
                UsageEventKind.SCREEN_ON -> Unit
            }
            lastAtMs = event.atMs
        }

        fun finish(nowMs: Long): PhoneUse {
            leaveFront(nowMs)
            endUnlock(null)
            return PhoneUse(stretches, unlocks)
        }

        private fun open(packageName: String, atMs: Long) {
            leaveFront(atMs)
            front = Front(packageName, atMs)
            if (unlockedAtMs != null) opened += packageName
        }

        private fun unlock(atMs: Long) {
            if (unlockedAtMs != null) return
            unlockedAtMs = atMs
            front?.let { opened += it.packageName }
        }

        private fun stop(atMs: Long) {
            leaveFront(atMs)
            endUnlock(atMs)
        }

        private fun leaveFront(atMs: Long) {
            front?.let { stretches += Stretch(it.packageName, it.sinceMs, atMs) }
            front = null
        }

        private fun endUnlock(atMs: Long?) {
            unlockedAtMs?.let { unlocks += Unlock(it, opened.toList(), atMs) }
            unlockedAtMs = null
            opened.clear()
        }
    }
}
