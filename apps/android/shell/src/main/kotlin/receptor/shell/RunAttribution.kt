package receptor.shell

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class RunProcess(
    val leaderPid: Int,
    val startTimeTicks: Long?,
    val isOwnSession: Boolean,
)

class RunAttribution(
    private val expectedUid: Int,
    private val readStat: (Int) -> ProcessStat? = ProcessStat::read,
    private val leaderWaitMs: Long = LEADER_WAIT_MS,
) {
    @Volatile private var leader: RunProcess? = null
    private val live = AtomicBoolean(true)
    private val ready = CountDownLatch(1)

    val isLive: Boolean get() = live.get()

    fun bindProcess(process: RunProcess) {
        if (leader == null) {
            leader = process
            ready.countDown()
        }
    }

    fun end() {
        live.set(false)
        ready.countDown()
    }

    fun admits(peerUid: Int, peerPid: Int): Boolean {
        if (!live.get()) return false
        if (peerUid != expectedUid || peerPid <= 0) return false
        if (!awaitLeader()) return false
        if (!live.get()) return false
        val bound = leader ?: return false
        val leaderStart = bound.startTimeTicks ?: return false
        val currentLeader = readStat(bound.leaderPid)
        if (currentLeader != null && currentLeader.startTimeTicks != leaderStart) return false
        val peer = readStat(peerPid) ?: return false
        if (peer.isZombie || peer.startTimeTicks < leaderStart) return false
        return if (bound.isOwnSession) {
            peer.sessionId == bound.leaderPid
        } else {
            isDescendant(peer, bound.leaderPid, leaderStart)
        }
    }

    private fun awaitLeader(): Boolean {
        if (leader != null) return true
        return try {
            ready.await(leaderWaitMs, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }

    private fun isDescendant(peer: ProcessStat, leaderPid: Int, leaderStart: Long): Boolean {
        var current: ProcessStat? = peer
        val seen = mutableSetOf<Int>()
        repeat(MAX_ANCESTOR_HOPS) {
            val stat = current ?: return false
            if (stat.pid == leaderPid) return stat.startTimeTicks == leaderStart
            if (!seen.add(stat.pid)) return false
            val parentPid = stat.parentPid
            if (parentPid <= 1) return false
            val parent = readStat(parentPid) ?: return false
            if (parent.startTimeTicks > stat.startTimeTicks) return false
            current = parent
        }
        return false
    }

    companion object {
        private const val LEADER_WAIT_MS = 2_000L
        private const val MAX_ANCESTOR_HOPS = 64
    }
}
