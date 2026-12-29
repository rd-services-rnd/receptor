package receptor.core.apps

import java.time.LocalDate

data class UsageDay(
    val date: LocalDate,
    val isComplete: Boolean,
    val appMs: Long,
    val unlocks: Int?,
    val quickChecks: Int?,
    val busiestHours: List<Hour>,
    val openedFirst: List<OpenedFirst>,
) {
    data class Hour(val hour: Int, val appMs: Long)
    data class OpenedFirst(val packageName: String, val times: Int)
}
