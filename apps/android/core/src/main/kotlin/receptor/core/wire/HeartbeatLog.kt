package receptor.core.wire

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import receptor.core.Clock

class HeartbeatLog(private val clock: Clock) {
    private class Heard(val report: RuntimeHeartbeat, val atMs: Long)

    private val heard = MutableStateFlow<Heard?>(null)
    @Volatile private var expectedFromMs: Long = clock.now()

    val lastReport: RuntimeHeartbeat? get() = heard.value?.report

    fun record(report: RuntimeHeartbeat) {
        heard.value = Heard(report, clock.now())
    }

    fun forget() {
        heard.value = null
        expectReportFromNow()
    }

    fun expectReportFromNow() {
        expectedFromMs = clock.now()
    }

    fun findReportAgoMs(): Long? = heard.value?.let { clock.now() - it.atMs }

    suspend fun findReportAfter(ask: () -> Unit, waitMs: Long, isAnswer: (RuntimeHeartbeat) -> Boolean): RuntimeHeartbeat? {
        val before = heard.value
        ask()
        return withTimeoutOrNull(waitMs) {
            heard.filterNotNull().first { it !== before && isAnswer(it.report) }.report
        }
    }

    fun expectedReportForMs(): Long = clock.now() - expectedFromMs
}
