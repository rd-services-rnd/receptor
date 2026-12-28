package app.receptor.broker.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import app.receptor.broker.BrokerApp
import receptor.core.policy.AgentMode

@Composable
internal fun AskStepDown(app: BrokerApp, connectionId: String?, onAsked: () -> Unit) {
    val asker = rememberPermissionAsker(app)
    LaunchedEffect(connectionId) {
        if (connectionId == null) return@LaunchedEffect
        asker.narrowAgent(connectionId, AgentMode.BRAKE)
        onAsked()
    }
}
