package app.receptor.broker.ui.screens.agent

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.rememberFingerprint
import receptor.core.auth.Connection

@Composable
internal fun rememberAgentResume(app: BrokerApp): (Connection) -> Unit {
    val context = LocalContext.current
    val fp = rememberFingerprint()
    return { connection ->
        fp.ask(context.getString(R.string.connections_resume_fingerprint, connection.name)) {
            app.agentPauses.resumeFromOwner(connection.id)
        }
    }
}
