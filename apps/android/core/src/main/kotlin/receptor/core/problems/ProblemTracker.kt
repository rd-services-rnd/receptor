package receptor.core.problems

class ProblemTracker(record: ProblemRecord, private val startedAtMs: Long, private val settleMs: Long = SETTLE_MS) {
    data class Update(val toShow: Set<ProblemConcern>, val toClear: Set<ProblemConcern>)

    var record: ProblemRecord = record
        private set

    private val changingSince = mutableMapOf<OwnerProblem, Long>()

    fun update(current: Set<OwnerProblem>, nowMs: Long): Update {
        val told = record.told
        val changing = (current - told) + (told - current)
        changingSince.keys.retainAll(changing)
        changing.forEach { changingSince.getOrPut(it) { nowMs } }
        val settled = changing.filterTo(mutableSetOf()) { nowMs - changingSince.getValue(it) >= settleMs }
        changingSince.keys.removeAll(settled)
        val news = settled intersect current
        val toShow = news.toConcerns()
        val ended = if (nowMs - startedAtMs >= settleMs) (told - current).toConcerns() else emptySet()
        val nextTold = (told - settled) + news
        record = ProblemRecord(nextTold, record.dismissed intersect nextTold)
        return Update(toShow, ended - toShow)
    }

    fun forgetUnsettled() = changingSince.clear()

    fun dismiss(problem: OwnerProblem) {
        record = ProblemRecord(record.told + problem, record.dismissed + problem)
    }

    private fun Set<OwnerProblem>.toConcerns(): Set<ProblemConcern> = mapTo(linkedSetOf()) { it.concern }

    companion object {
        const val SETTLE_MS = 120_000L
    }
}
