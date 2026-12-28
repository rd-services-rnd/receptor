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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import receptor.core.abilities.AbilityId
import receptor.core.policy.CameraAccess
import receptor.core.cli.Call
import receptor.core.cli.CamPhoto
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal class CameraRequests(private val app: BrokerApp) {
    class Request(val call: Call, val lens: CamPhoto.Lens, val throughScreen: Boolean) {
        val result = CompletableDeferred<CamPhoto.Photo>()
        val claimed = AtomicBoolean()
        val ready = AtomicBoolean()
    }

    private val current = AtomicReference<Request>()

    fun claim(): Request? = current.get()?.takeIf { it.ready.get() && it.result.isActive && it.claimed.compareAndSet(false, true) }

    fun checkAccess(call: Call) {
        val actor = call.caller.connectionId
        if (app.access.isPaused() || app.agentPauses.isPaused(actor)) throw Reasons.fail(Reason.PAUSED, "Access is paused.")
        val access = CameraAccess.forAgent(OwnerPermissions.findAgent(app, actor)?.settings)
        if (access == CameraAccess.BLOCKED) {
            throw Reasons.fail(Reason.READ_ONLY, "This agent cannot take photos.")
        }
        if (access != call.cameraAccess) throw Reasons.fail(Reason.NEVER, "Camera access changed. Try again.")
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
        if (current.get()?.throughScreen == true && (access != CameraAccess.THROUGH_SCREEN || !canUseScreen(actor))) {
            throw CameraLaunch.unavailable()
        }
    }

    private fun canUseScreen(actor: String) = CameraLaunch.canUseScreen(
        app.prefs.isAbilityOn(AbilityId.SCREEN) && app.prefs.isAgentAbilityOn(actor, AbilityId.SCREEN),
        app.screen.isEnabled(),
    )

    suspend fun capture(call: Call, lens: CamPhoto.Lens): CamPhoto.Photo {
        val request = Request(call, lens, throughScreen = !app.isForeground)
        if (!current.compareAndSet(null, request)) throw Reasons.fail(Reason.BUSY, "The camera is in use.")
        try {
            withContext(Dispatchers.Main) {
                checkAccess(call)
                request.ready.set(true)
                CameraLaunch.open(
                    foreground = !request.throughScreen && app.isForeground,
                    canUseScreen = { request.throughScreen && canUseScreen(call.caller.connectionId) },
                    direct = { app.startActivity(Intent(app, CaptureActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
                    throughScreen = { op, args ->
                        val intent = Intent(app, CaptureActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        ApprovedActivity.send(app, intent, op, args)
                    },
                )
            }
            return withTimeoutOrNull(TIMEOUT_MS) { request.result.await() }
                ?: throw Reasons.fail(Reason.UNAVAILABLE, "Camera preview timed out. Open Receptor and try again.")
        } finally {
            current.compareAndSet(request, null)
            request.result.cancel()
        }
    }

    private companion object {
        const val TIMEOUT_MS = 20_000L
    }
}
