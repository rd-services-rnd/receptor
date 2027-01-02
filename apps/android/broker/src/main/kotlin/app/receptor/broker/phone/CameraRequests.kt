package app.receptor.broker.phone

import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import app.receptor.broker.apps.ApprovedActivity
import app.receptor.broker.BrokerApp
import app.receptor.broker.CaptureActivity
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.risk.Risks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import receptor.core.abilities.AbilityId
import receptor.core.policy.CameraAccess
import receptor.core.cli.Call
import receptor.core.cli.CamPhoto
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.policy.CameraSessions
import receptor.core.policy.CameraSessions.Session
import android.os.SystemClock

internal class CameraRequests(private val app: BrokerApp) {
    val sessions = CameraSessions(SystemClock::elapsedRealtime)
    @Volatile private var launchedThroughScreen = 0L

    fun end(actor: String? = null) {
        sessions.active()?.takeIf { actor == null || it.actor == actor }?.let { sessions.end(it) }
    }

    fun checkDelivery(call: Call) = checkAccess(sessions.requireSession(call))

    fun checkAccess(session: Session) {
        val actor = session.actor
        val connection = app.auth.connection(actor)
        if (sessions.active() !== session || connection == null || !session.belongsTo(actor, connection.grant) || !app.auth.isSignedIn(actor)) {
            throw Reasons.fail(Reason.UNAVAILABLE, "Camera session ended.")
        }
        if (app.approvals.anyWaiting()) throw Reasons.fail(Reason.BUSY, "Another request is waiting.")
        if (app.access.isPaused() || app.agentPauses.isPaused(actor)) throw Reasons.fail(Reason.PAUSED, "Access is paused.")
        val access = CameraAccess.forAgent(OwnerPermissions.findAgent(app, actor)?.settings)
        if (access == CameraAccess.BLOCKED) {
            throw Reasons.fail(Reason.READ_ONLY, "This agent cannot take photos.")
        }
        if (access != session.access) throw Reasons.fail(Reason.NEVER, "Camera access changed. Try again.")
        if (!app.prefs.isAbilityOn(AbilityId.CAMERA) || !app.prefs.isAgentAbilityOn(actor, AbilityId.CAMERA)) {
            throw Reasons.fail(Reason.ABILITY_OFF, "Camera is off for this agent.")
        }
        if (!Risks.isSwitchedOn(app, Risks.Switch.CAMERA)) {
            throw Reasons.fail(Reason.ABILITY_OFF, "Camera is off under Risky abilities.")
        }
        if (app.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            throw Reasons.fail(Reason.UNAVAILABLE, "Allow camera access in Receptor.")
        }
        if (!app.getSystemService(PowerManager::class.java).isInteractive || app.getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            throw Reasons.fail(Reason.LOCKED, "Unlock the phone and try again.")
        }
        if (launchedThroughScreen == session.id && (access != CameraAccess.THROUGH_SCREEN || !canUseScreen(actor))) {
            throw CameraLaunch.unavailable()
        }
    }

    private fun canUseScreen(actor: String) = CameraLaunch.canUseScreen(
        app.prefs.isAbilityOn(AbilityId.SCREEN) && app.prefs.isAgentAbilityOn(actor, AbilityId.SCREEN),
        app.screen.isEnabled(),
    )

    suspend fun capture(call: Call, lens: CamPhoto.Lens): CamPhoto.Photo {
        val session = sessions.requireSession(call)
        val shot = sessions.submit(call, lens)
        if (session.count == 0) withContext(Dispatchers.Main) {
            val foreground = app.isForeground
            if (!foreground) launchedThroughScreen = session.id
            checkAccess(session)
            val intent = Intent(app, CaptureActivity::class.java)
                .putExtra(SESSION_ID, session.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            CameraLaunch.open(
                foreground = foreground,
                canUseScreen = { canUseScreen(session.actor) },
                direct = { app.startActivity(intent) },
                throughScreen = { op, args -> ApprovedActivity.send(app, intent, op, args) },
            )
            session.launchFinished.complete(Unit)
        }
        return withTimeoutOrNull(PREVIEW_TIMEOUT_MS) { shot.result.await() }
            ?: throw Reasons.fail(Reason.UNAVAILABLE, "Camera preview timed out. Open Receptor and try again.")
    }

    companion object {
        const val SESSION_ID = "cameraSession"
        private const val PREVIEW_TIMEOUT_MS = 20_000L
    }
}
