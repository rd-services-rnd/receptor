package app.receptor.broker.ui.screens.agent

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.rememberFingerprint
import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.BannerAction
import app.receptor.uikit.page.BannerTone
import app.receptor.uikit.theme.Dimens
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

@Composable
internal fun PausedAgentBanner(app: BrokerApp, connection: Connection, title: String) {
    val resume = rememberAgentResume(app)
    Banner(
        title,
        modifier = Modifier.padding(top = Dimens.labelGap),
        tone = BannerTone.Info,
        actions = listOf(BannerAction(stringResource(R.string.connections_resume)) { resume(connection) }),
    )
}
