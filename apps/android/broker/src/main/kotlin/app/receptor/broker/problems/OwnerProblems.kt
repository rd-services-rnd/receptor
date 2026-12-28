package app.receptor.broker.problems

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.notify.BrokerNotifications
import app.receptor.broker.ui.getStringWithArgs
import receptor.core.prefs.StoredKey.Fixed
import receptor.core.problems.OwnerProblem
import receptor.core.problems.ProblemConcern
import receptor.core.problems.ProblemRecord
import receptor.core.problems.ProblemTracker

internal class OwnerProblems(private val app: BrokerApp) {
    private val tracker = ProblemTracker(ProblemRecord.parse(app.db.find(Fixed.PROBLEMS), BrokerLog::recordFailure), app.clock.now())

    @Volatile
    var outage: ProblemWords? = null
        private set

    fun refreshOrRecordFailure() {
        BrokerLog.catchAndRecordFailure("Problem check failed") { refresh() }
    }

    @Synchronized
    private fun refresh() {
        if (app.access.isPaused() || !app.prefs.setupDone) {
            outage = null
            return tracker.forgetUnsettled()
        }
        val facts = app.readProblemFacts()
        val current = facts.toProblems()
        val before = tracker.record
        val update = tracker.update(current, app.clock.now())
        save(before)
        update.toShow.forEach { concern ->
            ProblemWords.find(concern, facts, app::getStringWithArgs)?.let { BrokerNotifications.showProblem(app, concern, it) }
        }
        update.toClear.forEach { BrokerNotifications.clearProblem(app, it) }
        outage = findOutage(current, tracker.record.told)?.let { ProblemWords.find(it, facts, app::getStringWithArgs) }
    }

    fun refreshIfTold() {
        if (hasTold()) refreshOrRecordFailure()
    }

    @Synchronized
    private fun hasTold(): Boolean = tracker.record.told.isNotEmpty()

    @Synchronized
    fun isDismissed(problem: OwnerProblem): Boolean = problem in tracker.record.dismissed

    @Synchronized
    fun dismiss(problem: OwnerProblem) {
        val before = tracker.record
        tracker.dismiss(problem)
        save(before)
        BrokerNotifications.clearProblem(app, problem.concern)
        app.changed()
    }

    private fun save(before: ProblemRecord) {
        if (tracker.record != before) app.db.save(Fixed.PROBLEMS, tracker.record.toStored())
    }
}

internal fun findOutage(current: Set<OwnerProblem>, told: Set<OwnerProblem>): ProblemConcern? =
    (current intersect told).map { it.concern }.filter { it.stopsEveryAgent }.minOrNull()
