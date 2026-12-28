package app.receptor.broker.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.connection.askShellForReport
import app.receptor.broker.connection.restartShellAndWait
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal enum class DiagnosticsBusy(val label: Int) {
    CHECKING(R.string.settings_checking),
    RESTARTING(R.string.settings_restarting),
}

@Stable
internal class DiagnosticsRun(
    private val scope: CoroutineScope,
    private val askForReport: suspend () -> Boolean,
    private val restartAndWait: suspend () -> Boolean,
) {
    var busy by mutableStateOf<DiagnosticsBusy?>(null)
        private set
    var hasNoAnswer by mutableStateOf(false)
        private set
    var finished by mutableIntStateOf(0)
        private set

    fun checkAgain() = run(DiagnosticsBusy.CHECKING, askForReport)

    fun restart() = run(DiagnosticsBusy.RESTARTING, restartAndWait)

    private fun run(kind: DiagnosticsBusy, awaitAnswer: suspend () -> Boolean) {
        if (busy != null) return
        busy = kind
        hasNoAnswer = false
        scope.launch {
            hasNoAnswer = !awaitAnswer()
            finished++
            busy = null
        }
    }
}

@Composable
internal fun rememberDiagnosticsRun(app: BrokerApp): DiagnosticsRun {
    val scope = rememberCoroutineScope()
    return remember(app) { DiagnosticsRun(scope, app::askShellForReport, app::restartShellAndWait) }
}
