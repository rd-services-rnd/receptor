package app.receptor.broker.approval

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import app.receptor.broker.ApprovalActivity
import app.receptor.broker.R
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import kotlinx.coroutines.delay

private const val RAN_OUT_NOTICE_MS = 3_000

@Composable
internal fun ApprovalActivity.RanOut(requestId: String, heading: String, isAnotherWaiting: Boolean, onEnd: () -> Unit) {
    LaunchedEffect(requestId, isAnotherWaiting) {
        if (!isAnotherWaiting) delay(getReadingTimeMs(RAN_OUT_NOTICE_MS))
        onEnd()
    }
    RanOutPage(heading, onClose = { finish() })
}

@Composable
internal fun RanOutPage(heading: String, onClose: () -> Unit) =
    ResultPage(Glyphs.history, ReceptorTheme.colors.text2, heading, stringResource(R.string.approval_ended_nothing_done), onClose)

private fun Context.getReadingTimeMs(usualMs: Int): Long =
    getSystemService(AccessibilityManager::class.java)
        .getRecommendedTimeoutMillis(usualMs, AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS).toLong()
