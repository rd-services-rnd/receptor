package receptor.core.policy

class LateHeartbeat(val instance: String, val sinceStopMs: Long) {
    val sinceStopSeconds get() = sinceStopMs / 1000

    companion object {
        const val GRACE_MS = 30_000L

        fun find(stop: ShellStop, instance: String?, nowMs: Long): LateHeartbeat? {
            if (stop !is ShellStop.Sent || instance != stop.instance) return null
            val sinceStopMs = nowMs - stop.atMs
            if (sinceStopMs < GRACE_MS) return null
            return LateHeartbeat(instance, sinceStopMs)
        }
    }
}
