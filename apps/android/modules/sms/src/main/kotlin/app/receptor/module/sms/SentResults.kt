package app.receptor.module.sms

import android.app.Activity

internal class SentResults(private val partCount: Int) {
    enum class Outcome { SENT, FAILED, TIMED_OUT }

    private val lock = Object()
    private val sentParts = mutableSetOf<Int>()
    private var hasFailed = false

    init { require(partCount > 0) }

    fun record(part: Int, resultCode: Int) = synchronized(lock) {
        if (part !in 0 until partCount) return@synchronized
        if (resultCode == Activity.RESULT_OK) sentParts.add(part) else hasFailed = true
        lock.notifyAll()
    }

    fun await(timeoutMs: Long): Outcome = synchronized(lock) {
        val endsAtMs = System.nanoTime() / NANOS_PER_MS + timeoutMs
        while (!hasFailed && sentParts.size < partCount) {
            val leftMs = endsAtMs - System.nanoTime() / NANOS_PER_MS
            if (leftMs <= 0) return@synchronized Outcome.TIMED_OUT
            lock.wait(leftMs)
        }
        if (hasFailed) Outcome.FAILED else Outcome.SENT
    }

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
    }
}
