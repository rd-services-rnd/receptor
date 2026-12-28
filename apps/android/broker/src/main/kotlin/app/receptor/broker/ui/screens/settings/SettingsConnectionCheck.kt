package app.receptor.broker.ui.screens.settings

import app.receptor.broker.R
import app.receptor.uikit.page.Tone
import receptor.core.doctor.ShellCondition

internal fun buildConnectionCheck(condition: ShellCondition, getText: (Int) -> String, toSpan: (Long) -> String, restart: () -> Unit): Check {
    val name = getText(R.string.settings_receptor)
    val noAnswer = getText(R.string.feed_no_answer)
    val restartLabel = getText(R.string.settings_fix_restart)
    return when (condition) {
        ShellCondition.Paused -> Check(getText(R.string.common_paused), Tone.Ask)
        is ShellCondition.StartFailed -> Check(getText(R.string.settings_check_couldnt_start).format(name), Tone.Danger, restartLabel, restart)
        ShellCondition.Starting -> Check(noAnswer, Tone.Ask, restartLabel, restart)
        is ShellCondition.Silent -> condition.lastReportAgoMs
            ?.let { Check(getText(R.string.settings_check_last_answered_ago).format(name, toSpan(it)), Tone.Danger, restartLabel, restart) }
            ?: Check(noAnswer, Tone.Danger, restartLabel, restart)
        is ShellCondition.NotRunning -> Check(getText(R.string.settings_check_not_running).format(name), Tone.Danger, restartLabel, restart)
        is ShellCondition.Reporting -> Check(getText(R.string.settings_check_answered_ago).format(name, toSpan(condition.lastReportAgoMs)), Tone.Ok)
    }
}
