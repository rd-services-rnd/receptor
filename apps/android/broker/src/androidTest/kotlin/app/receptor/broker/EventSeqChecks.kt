package app.receptor.broker

import receptor.core.events.EventKind
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

object EventSeqChecks {
    private const val THREADS = 8
    private const val EVENTS_PER_THREAD = 200
    private const val ROUNDS = 5

    fun verify(app: BrokerApp): Int {
        check(app.triggers.all().isEmpty()) { "Event sequence checks need no triggers" }
        repeat(ROUNDS) {
            val start = CountDownLatch(1)
            val recorded = List(THREADS) { mutableListOf<Long>() }
            val writers = recorded.map { seqs ->
                thread {
                    start.await()
                    repeat(EVENTS_PER_THREAD) { seqs += app.events.record(EventKind.BOOT) }
                }
            }
            start.countDown()
            writers.forEach { it.join() }
            check(app.events.lastSeq() == recorded.flatten().max()) { "Latest event sequence went backwards" }
        }
        return ROUNDS
    }
}
