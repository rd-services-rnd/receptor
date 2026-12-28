package app.receptor.broker.ui.screens.activity

import app.receptor.broker.*
import app.receptor.broker.ui.*
import android.content.Context
import app.receptor.broker.activity.ActivityFeed.Kind
import app.receptor.broker.activity.ActivityFeed.Line
import app.receptor.broker.activity.PlainExec
import receptor.core.activity.Fix

internal data class FeedItem(val line: Line, val count: Int = 1, val execs: List<Line> = emptyList(), val repeats: List<Line> = emptyList()) {
    val entrySeqs: List<Long> get() = (listOf(line) + repeats).flatMap { entry -> listOf(entry.seq) + entry.steps.map { it.seq } }.filter { it > 0 }.distinct()

    val failedExecCount: Int get() = execs.count { it.worthALook }

    val hasUnsaidFailure: Boolean get() = line.hasFailedExit && line.kind != Kind.REFUSED && failedExecCount == 0 && line.steps.all { it.ok }

    fun second(context: Context): String? =
        if (failedExecCount > 0) context.getString(R.string.activity_shell_failed_count, failedExecCount.toString()) else line.second

    fun sentence(context: Context): String = when {
        execs.size > 1 -> context.getString(PlainExec.getByKind(line.kind).ranMany, execs.size.toString())
        count > 1 -> context.getString(R.string.feed_repeated, line.sentence, count.toString())
        else -> line.sentence
    }
}

internal data class FeedDay(val at: Long, val items: List<FeedItem>)

private const val RUN_GAP_MS = 5 * 60_000L

private fun Line.collapsible() = pendingRequestId == null && steps.isEmpty() && refusal == null

private fun Line.isPlainExecLine() = isPlainExec && steps.isEmpty()

private fun isSameRun(previous: Line, next: Line) =
    previous.actor == next.actor && previous.who == next.who && previous.at - next.at < RUN_GAP_MS

internal fun groupFeed(lines: List<Line>): List<FeedDay> {
    val days = mutableListOf<FeedDay>()
    var items = mutableListOf<FeedItem>()
    var last: Line? = null
    fun closeDay() {
        if (items.isNotEmpty()) days += FeedDay(items.first().line.at, items)
        items = mutableListOf()
    }
    for (l in lines) {
        val prev = last
        if (prev != null && !sameDay(prev.at, l.at)) closeDay()
        val top = items.lastOrNull().takeIf { prev != null && isSameRun(prev, l) }
        when {
            top != null && l.isPlainExecLine() && top.line.isPlainExecLine() && top.line.kind == l.kind ->
                items[items.lastIndex] = top.copy(execs = (top.execs.ifEmpty { listOf(top.line) }) + l)
            top != null && top.execs.isEmpty() && l.collapsible() && top.line.collapsible() &&
                top.line.kind == l.kind && top.line.sentence == l.sentence && top.line.second == l.second ->
                items[items.lastIndex] = top.copy(count = top.count + 1, repeats = top.repeats + l)
            else -> items += FeedItem(l)
        }
        last = l
    }
    closeDay()
    return days
}

internal fun lastFive(app: BrokerApp, fixesOnCards: Set<Fix>): List<FeedDay> =
    groupFeed(listLinesNotOnCards(app.activity.lines(80), fixesOnCards) { findLineFix(app, it) }.take(5))

internal fun listLinesNotOnCards(lines: List<Line>, fixesOnCards: Set<Fix>, findFix: (Line) -> Fix?): List<Line> =
    if (fixesOnCards.isEmpty()) lines else lines.filterNot { findFix(it) in fixesOnCards }
