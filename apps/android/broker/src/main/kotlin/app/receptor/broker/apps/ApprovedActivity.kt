package app.receptor.broker.apps

import android.app.PendingIntent
import android.content.Intent
import app.receptor.broker.BrokerApp
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import java.util.concurrent.atomic.AtomicInteger
import receptor.core.modules.screen.ScreenCall
import receptor.core.modules.screen.ScreenReply
import receptor.core.modules.screen.ScreenRequest

internal object ApprovedActivity {
    private const val CONFIRM_MS = 2_000L
    private const val CHECK_INTERVAL_MS = 100L
    private val requestCodes = AtomicInteger()

    suspend fun open(
        foreground: Boolean,
        target: String,
        direct: () -> Unit,
        front: suspend () -> String?,
        expected: String = target,
        findLockedFailure: () -> CommandFailure? = { null },
        throughScreen: suspend (ScreenCall<ScreenRequest.TargetApp, ScreenReply.Empty>, ScreenRequest.TargetApp) -> Unit,
    ) {
        if (foreground) direct()
        else throughScreen(ScreenCall.OPEN_ACTIVITY, ScreenRequest.TargetApp(target))
        withTimeoutOrNull(CONFIRM_MS) {
            do {
                while (front() != expected) delay(CHECK_INTERVAL_MS)
                delay(CHECK_INTERVAL_MS)
            } while (front() != expected)
            true
        } ?: throw findLockedFailure() ?: Reasons.fail(Reason.UNAVAILABLE, "Receptor couldn't confirm that the app opened.",
            "Ask the owner to press Home and tap the app icon or search for the app.")
    }

    suspend fun <Q : ScreenRequest> send(app: BrokerApp, intent: Intent, op: ScreenCall<Q, ScreenReply.Empty>, args: Q) {
        val activity = PendingIntent.getActivity(
            app, requestCodes.decrementAndGet(), intent,
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT,
        )
        try {
            app.moduleClient.sendApprovedActivity(op, args, activity)
        } finally {
            activity.cancel()
        }
    }
}
