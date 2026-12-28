package receptor.core.doctor

sealed interface ShellCondition {
    data object Paused : ShellCondition
    data class StartFailed(val error: String) : ShellCondition
    data object Starting : ShellCondition
    data class Silent(val lastReportAgoMs: Long?) : ShellCondition
    data class NotRunning(val lastReportAgoMs: Long) : ShellCondition
    data class Reporting(val lastReportAgoMs: Long) : ShellCondition

    companion object {
        fun build(isPaused: Boolean, startError: String?, report: ShellReport, expectedReportForMs: Long): ShellCondition {
            if (isPaused) return Paused
            if (startError != null) return StartFailed(startError)
            val isOverdue = expectedReportForMs >= ShellReport.STALE_AFTER_MS
            return when (report) {
                ShellReport.None -> if (isOverdue) Silent(null) else Starting
                is ShellReport.Received -> when {
                    report.lastReportAgoMs >= ShellReport.STALE_AFTER_MS -> if (isOverdue) Silent(report.lastReportAgoMs) else Starting
                    !report.isRunning -> NotRunning(report.lastReportAgoMs)
                    else -> Reporting(report.lastReportAgoMs)
                }
            }
        }
    }
}
