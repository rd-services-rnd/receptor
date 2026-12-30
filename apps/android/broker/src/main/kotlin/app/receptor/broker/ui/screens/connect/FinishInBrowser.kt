package app.receptor.broker.ui.screens.connect

import android.content.Intent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.broker.ui.openIntent
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.page.DecisionPage
import app.receptor.uikit.page.Para

@Composable
internal fun FinishInBrowser(agent: String, isOnThisPhone: Boolean, onUp: () -> Unit) {
    val context = LocalContext.current
    DecisionPage(stringResource(R.string.connect_finish_title), onUp, actions = {
        if (isOnThisPhone) FilledButton(stringResource(R.string.connect_finish_open), { openIntent(context, browser) }, Modifier.fillMaxWidth())
    }) { Para(stringResource(R.string.connect_finish_line, agent)) }
}

private val browser: Intent get() =
    Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
