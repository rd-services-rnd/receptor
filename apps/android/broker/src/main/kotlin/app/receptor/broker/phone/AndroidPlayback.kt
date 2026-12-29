package app.receptor.broker.phone

import android.content.ComponentName
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.NotifListener
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.apps.AppGate
import app.receptor.broker.risk.markSessionUntrustedAndWarn
import receptor.core.abilities.AbilityId
import receptor.core.apps.AppLabels.Fallback
import receptor.core.cli.AgentLabel
import receptor.core.cli.Call
import receptor.core.cli.MediaAction
import receptor.core.cli.PausedText
import receptor.core.cli.Playback
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import kotlin.math.roundToInt

internal class AndroidPlayback(private val broker: BrokerApp) : Playback {
    private val audio get() = broker.getSystemService(AudioManager::class.java)

    override fun requireAccess(call: Call) {
        if (broker.access.isPaused()) throw Reasons.fail(Reason.PAUSED, PausedText.buildReceptorPaused(broker.prefs.ownerName))
        broker.policy.findAgentPauseRefusal(call.caller)?.let { throw it }
        Abilities.check(broker, call)?.let { throw it }
        if (!NotifListener.isEnabled(broker)) throw notificationAccessOff(AbilityId.PLAYBACK)
    }

    override fun isHidden(packageName: String) = HiddenNotifications.isHidden(broker, packageName)

    override fun listSessions(): List<Playback.Session> {
        val manager = broker.getSystemService(MediaSessionManager::class.java)
        val listener = ComponentName(broker, NotifListener::class.java)
        val controllers = try {
            manager.getActiveSessions(listener)
        } catch (failure: SecurityException) {
            BrokerLog.recordFailure("Media session access denied")
            throw notificationAccessOff(AbilityId.PLAYBACK)
        }
        return controllers.mapNotNull { controller ->
            val playback = controller.playbackState ?: return@mapNotNull null
            val state = when (playback.state) {
                PlaybackState.STATE_PLAYING -> Playback.State.PLAYING
                PlaybackState.STATE_PAUSED -> Playback.State.PAUSED
                else -> return@mapNotNull null
            }
            Player(controller, state, playback.actions)
        }
    }

    override suspend fun markUntrusted(call: Call) = markSessionUntrustedAndWarn(broker, call, "media information")

    override fun getVolume(): Int {
        val min = audio.getStreamMinVolume(STREAM)
        val range = audio.getStreamMaxVolume(STREAM) - min
        if (range <= 0) return 0
        return ((audio.getStreamVolume(STREAM) - min) * 100.0 / range).roundToInt().coerceIn(0, 100)
    }

    override fun setVolume(percent: Int) {
        val min = audio.getStreamMinVolume(STREAM)
        val range = audio.getStreamMaxVolume(STREAM) - min
        if (audio.isVolumeFixed || range <= 0) throw Reasons.fail(Reason.UNAVAILABLE, "Media volume is fixed.")
        val index = min + (range * percent / 100.0).roundToInt()
        try {
            audio.setStreamVolume(STREAM, index, 0)
        } catch (failure: SecurityException) {
            BrokerLog.recordFailure("Media volume change denied")
            throw Reasons.fail(Reason.UNAVAILABLE, "Android refused the media volume change.")
        }
        if (audio.getStreamVolume(STREAM) != index) throw Reasons.fail(Reason.UNAVAILABLE, "Android didn't apply the requested media volume.")
    }

    private inner class Player(
        private val controller: MediaController,
        override val state: Playback.State,
        private val actions: Long,
    ) : Playback.Session {
        override val packageName = controller.packageName
        override val app by lazy {
            broker.labels.readOrUsePackageName(packageName, Fallback.ANY_FAILURE)
                .filterNot(AgentLabel::isUnsafe).trim().ifEmpty { packageName }
        }
        private val metadata by lazy { controller.metadata }
        override val title get() = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
        override val artist get() = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)

        override fun isSameSession(other: Playback.Session) =
            other is Player && controller.sessionToken == other.controller.sessionToken

        override fun requireControlAllowed() = AppGate.requirePlaybackAllowed(broker, packageName)

        override fun supports(action: MediaAction) = actions and controls.getValue(action).flag != 0L

        override fun send(action: MediaAction) {
            controls.getValue(action).dispatch(controller.transportControls)
        }
    }

    private class Control(val flag: Long, val dispatch: (MediaController.TransportControls) -> Unit)

    private companion object {
        val controls = mapOf(
            MediaAction.PLAY to Control(PlaybackState.ACTION_PLAY) { it.play() },
            MediaAction.PAUSE to Control(PlaybackState.ACTION_PAUSE) { it.pause() },
            MediaAction.NEXT to Control(PlaybackState.ACTION_SKIP_TO_NEXT) { it.skipToNext() },
            MediaAction.PREVIOUS to Control(PlaybackState.ACTION_SKIP_TO_PREVIOUS) { it.skipToPrevious() },
        )
        const val STREAM = AudioManager.STREAM_MUSIC
    }
}
