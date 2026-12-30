package app.receptor.broker.ui.screens.connect

import app.receptor.uikit.page.Card
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.drawing.SceneDrawing
import app.receptor.broker.ui.screens.setup.scenes.Scenes
import androidx.compose.foundation.layout.height
import android.content.Intent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.broker.ui.openIntentWithoutAppInfo
import app.receptor.uikit.R as KitR
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.page.DecisionPage
import app.receptor.uikit.page.ResultPage
import app.receptor.uikit.page.Para

@Composable
internal fun FinishConnecting(agent: String, isOnThisPhone: Boolean, onUp: () -> Unit) {
    val context = LocalContext.current
    val title = if (isOnThisPhone) R.string.connect_finish_title else R.string.connect_finish_elsewhere
    DecisionPage(stringResource(title), onUp, actions = {
        if (isOnThisPhone) FilledButton(stringResource(R.string.connect_finish_open), { openIntentWithoutAppInfo(context, browser) }, Modifier.fillMaxWidth())
    }) {
        Card(picture = { SceneDrawing(Scenes.handOver, Modifier.fillMaxWidth().height(Dimens.drawing)) }) {
            Para(stringResource(R.string.connect_finish_line, agent))
        }
    }
}

@Composable
internal fun NotCollected(agent: String, isOnThisPhone: Boolean, tryAgain: (Boolean) -> Unit, onUp: () -> Unit) =
    ResultPage(stringResource(R.string.connect_not_collected, agent), onUp, actions = {
        FilledButton(stringResource(KitR.string.common_try_again), { tryAgain(!isOnThisPhone) }, Modifier.fillMaxWidth())
        if (isOnThisPhone) QuietButton(stringResource(R.string.connect_try_computer), { tryAgain(true) }, edge = QuietEdge.START)
    }) {
        Para(stringResource(R.string.connect_not_collected_line))
        Para(stringResource(R.string.connect_nothing_shared))
    }

private val browser: Intent get() =
    Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
