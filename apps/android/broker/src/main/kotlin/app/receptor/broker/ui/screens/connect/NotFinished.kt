package app.receptor.broker.ui.screens.connect

import app.receptor.uikit.page.Card
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.drawing.SceneDrawing
import app.receptor.uikit.drawing.Scene
import androidx.annotation.StringRes
import receptor.core.connect.SetupEnding
import receptor.core.connect.SignInPlace
import app.receptor.broker.ui.screens.setup.scenes.Scenes
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.screens.setup.notificationsOn
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.broker.ui.openBrowser
import app.receptor.uikit.R as KitR
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.page.DecisionPage
import app.receptor.uikit.page.ShortPage
import app.receptor.uikit.page.Para

private class ReturnWords(@StringRes val title: Int, val scene: Scene)

private fun SignInPlace.toWords(): ReturnWords = when (this) {
    SignInPlace.THIS_PHONE -> ReturnWords(R.string.connect_finish_title, Scenes.toBrowser)
    SignInPlace.COMPUTER -> ReturnWords(R.string.connect_finish_computer, Scenes.handOver)
    SignInPlace.UNKNOWN -> ReturnWords(R.string.connect_finish_elsewhere, Scenes.handOver)
}

@Composable
internal fun FinishConnecting(agent: String, place: SignInPlace, onUp: () -> Unit) {
    val context = LocalContext.current
    val words = place.toWords()
    val resumed = rememberResumeCount()
    val isTold = remember(resumed) { notificationsOn(BrokerApp.of(context)) }
    val title = if (place == SignInPlace.THIS_PHONE && !isTold) R.string.connect_finish_return else words.title
    DecisionPage(stringResource(title, agent), onUp, actions = {
        if (place == SignInPlace.THIS_PHONE) FilledButton(stringResource(R.string.connect_finish_open), { openBrowser(context) }, Modifier.fillMaxWidth())
    }) {
        Card(picture = { SceneDrawing(words.scene, Modifier.fillMaxWidth().height(Dimens.drawing)) }, content = null)
    }
}

@Composable
internal fun NotCollected(agent: String, place: SignInPlace, tryAgain: (Boolean) -> Unit, onUp: () -> Unit) =
    ShortPage(toEndingTitle(SetupEnding.NOT_FINISHED, agent), onUp, actions = {
        FilledButton(stringResource(KitR.string.common_try_again), { tryAgain(place != SignInPlace.THIS_PHONE) }, Modifier.fillMaxWidth())
        if (place == SignInPlace.THIS_PHONE) QuietButton(stringResource(R.string.connect_try_computer), { tryAgain(true) }, edge = QuietEdge.START)
    }) {
        Para(stringResource(R.string.connect_not_collected_line))
        Para(stringResource(R.string.connect_nothing_shared))
    }
