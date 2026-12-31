package app.receptor.broker.ui

import android.app.KeyguardManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.receptor.broker.BrokerApp
import app.receptor.broker.approval.openRequest
import app.receptor.uikit.sheet.rememberResumeCount
import kotlinx.coroutines.delay

private const val KEYGUARD_POLL_MS = 250L

@Composable
internal fun OpenWaitingSignIn(app: BrokerApp, isInSetup: Boolean, tick: Long) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val resumed = rememberResumeCount()
    val pendingId = remember(tick, resumed, isInSetup) {
        val attempt = if (isInSetup) app.prefs.findSetupPlace().attempt else null
        app.approvals.findSignIn { attempt?.isAskedBy(it) != false }?.id
    } ?: return
    LaunchedEffect(pendingId, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val keyguard = context.getSystemService(KeyguardManager::class.java) ?: return@repeatOnLifecycle
            while (keyguard.isKeyguardLocked) delay(KEYGUARD_POLL_MS)
            if (app.approvals.find(pendingId) != null && !app.approvals.isClosedByOwner(pendingId)) openRequest(context, pendingId)
        }
    }
}
