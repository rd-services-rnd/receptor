package app.receptor.broker.ui

import app.receptor.uikit.control.LocalOnArmed
import app.receptor.uikit.theme.ReceptorTheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import app.receptor.broker.BrokerLog

private val recordArmed: (Any?) -> Unit = ArmedLog { BrokerLog.recordEvent("Approval answers armed") }::recordOncePerKey

@Composable
fun BrokerTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    ReceptorTheme(BrokerLog::recordFailure, dark) {
        CompositionLocalProvider(LocalOnArmed provides recordArmed, content = content)
    }
}
