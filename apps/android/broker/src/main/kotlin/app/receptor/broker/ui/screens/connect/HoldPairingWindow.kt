package app.receptor.broker.ui.screens.connect

import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.receptor.broker.BrokerApp
import app.receptor.broker.ui.LocalIsPreviewBeneath
import receptor.core.auth.PairingWindow
import receptor.core.connect.ConnectStep

@Composable
internal fun HoldPairingWindow(app: BrokerApp, step: ConnectStep, isConnected: Boolean) {
    if (LocalIsPreviewBeneath.current) return
    LifecycleResumeEffect(step, isConnected) {
        val windows = app.pairingWindows.listFor(step)
        windows.forEach(if (isConnected) PairingWindow::closeUnlessHeld else PairingWindow::hold)
        onPauseOrDispose {
            if (!isConnected) windows.forEach(PairingWindow::release)
        }
    }
}
