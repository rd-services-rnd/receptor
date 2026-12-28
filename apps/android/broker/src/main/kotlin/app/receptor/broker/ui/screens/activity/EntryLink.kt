package app.receptor.broker.ui.screens.activity

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.activity.items.ActivityLinkActions
import app.receptor.broker.activity.items.ShownLink
import app.receptor.broker.ui.copy
import app.receptor.broker.ui.rememberFingerprint
import kotlinx.coroutines.launch
import receptor.core.activity.ActivityLink
import receptor.core.activity.ActivityLinkState

@Composable
internal fun EntryLink(app: BrokerApp, link: ActivityLink, isSharedVersionGone: Boolean, onChange: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fingerprint = rememberFingerprint()
    val actions = remember(app) { ActivityLinkActions(app) }
    var shownUrl by remember(link.id) { mutableStateOf<String?>(null) }
    var problem by remember(link.id) { mutableStateOf<Int?>(null) }
    val showTitle = stringResource(R.string.activity_link_show)
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { shownUrl = null }
    fun show() {
        problem = null
        fingerprint.ask(showTitle) {
            scope.launch {
                when (val shown = actions.findUrl(link)) {
                    is ShownLink.Url -> shownUrl = shown.url
                    ShownLink.Offline -> problem = R.string.activity_link_offline
                    ShownLink.Ended -> onChange()
                }
            }
        }
    }
    fun end() {
        shownUrl = null
        scope.launch {
            problem = if (actions.end(link)) null else R.string.activity_link_not_ended
            onChange()
        }
    }
    ActivityLinkCard(
        link,
        state = ActivityLinkState.find(link, System.currentTimeMillis()),
        isSharedVersionGone = isSharedVersionGone,
        shownUrl = shownUrl,
        problem = problem,
        onShow = ::show,
        onCopy = { copy(context, context.getString(R.string.activity_link), it, isSensitive = true) },
        onEnd = ::end,
    )
}
