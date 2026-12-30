package app.receptor.broker.ui

import android.app.KeyguardManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.receptor.broker.BrokerApp
import app.receptor.broker.approval.Approvals
import app.receptor.broker.approval.openRequest
import app.receptor.uikit.sheet.rememberResumeCount
import kotlinx.coroutines.delay
import receptor.core.connect.SignInWait

private const val KEYGUARD_POLL_MS = 250L

@Composable
internal fun OpenWaitingSignIn(app: BrokerApp, tick: Long) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val resumed = rememberResumeCount()
    var openedIds by rememberSaveable { mutableStateOf(listOf<String>()) }
    val pendingId = remember(tick, resumed) {
        SignInWait.findPending(app.approvals.pending()) { it.kind == Approvals.Kind.SIGN_IN }?.id
    } ?: return
    LaunchedEffect(pendingId, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val keyguard = context.getSystemService(KeyguardManager::class.java) ?: return@repeatOnLifecycle
            while (keyguard.isKeyguardLocked) delay(KEYGUARD_POLL_MS)
            if (SignInWait.shouldAutoOpen(pendingId, isPreviewBeneath = false, isResumed = true, isKeyguardLocked = false, openedIds = openedIds.toSet())) {
                openedIds = openedIds + pendingId
                openRequest(context, pendingId)
            }
        }
    }
}
