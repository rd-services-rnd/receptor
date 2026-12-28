package app.receptor.broker.approval

import app.receptor.uikit.theme.Dimens
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.uikit.page.ProgressBar
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.theme.tabular
import kotlinx.coroutines.delay
import app.receptor.broker.approval.Approvals
import app.receptor.broker.R

private const val COUNTDOWN_TICK_MS = 200L
private const val COUNTDOWN_WARNING_MS = 20_000L

@Composable
internal fun Countdown(r: Approvals.Request, onRanOut: () -> Unit) {
    val c = ReceptorTheme.colors
    var now by remember(r.id) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(r.id) {
        while (true) {
            now = System.currentTimeMillis()
            if (now >= r.endsAt) { onRanOut(); break }
            delay(COUNTDOWN_TICK_MS)
        }
    }
    val left = (r.endsAt - now).coerceAtLeast(0)
    val secs = (left + 999) / 1000
    val label = R.string.approval_clock_says_no
    Row(verticalAlignment = Alignment.CenterVertically) {
        ProgressBar({ left.toFloat() / r.timeoutMs }, Modifier.weight(1f), colour = if (left < COUNTDOWN_WARNING_MS) c.ask else c.accent)
        Spacer(Modifier.width(Dimens.itemGap))
        Text(stringResource(label, secs / 60, "%02d".format(secs % 60)), style = ReceptorTheme.type.small.tabular(), color = c.text2)
    }
}
