package receptor.core.policy

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import receptor.core.cli.AgentLabel
import receptor.core.cli.Call
import receptor.core.cli.CamPhoto
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import java.security.MessageDigest

class CameraSessions(private val elapsedMs: () -> Long) {
    class Shot(val lens: CamPhoto.Lens) {
        val result = CompletableDeferred<CamPhoto.Photo>()
    }

    class Session internal constructor(call: Call, val id: Long, internal var lastPhotoMs: Long) {
        val actor = call.caller.connectionId
        val sender = AgentLabel.build(call.caller)
        val access = call.cameraAccess
        private val signIn = call.caller.signInId
        fun belongsTo(connectionId: String, grant: String) = actor == connectionId && signIn == receptor.core.sha256B64Url(grant)
        internal fun owns(call: Call) = actor == call.caller.connectionId && signIn == call.caller.signInId
        val launchFinished = CompletableDeferred<Unit>()
        val ended = CompletableDeferred<Unit>()
        val shots = Channel<Shot>(1)
        internal var pending: Call? = null
        internal var shot: Shot? = null
        internal var claimed = false
        internal val photos = mutableMapOf<String, Stamp>()
        @Volatile var count = 0
            internal set
    }

    internal class Stamp(val size: Int, val digest: ByteArray)
    private var serial = 0L
    private var current: Session? = null

    @Synchronized
    fun reserve(call: Call): Boolean {
        val previous = active()
        val session = previous ?: Session(call, ++serial, elapsedMs())
        if (!session.owns(call) || session.pending != null) {
            throw Reasons.fail(Reason.BUSY, "The camera is in use.")
        }
        if (session.access != call.cameraAccess) {
            end(session)
            throw cancelled()
        }
        current = session
        session.pending = call
        return previous == null
    }

    @Synchronized
    fun active(): Session? {
        val session = current ?: return null
        if (elapsedMs() - session.lastPhotoMs < IDLE_MS) return session
        end(session)
        return null
    }

    @Synchronized
    fun requireSession(call: Call): Session = active()?.takeIf { it.pending === call } ?: throw cancelled()

    @Synchronized
    fun submit(call: Call, lens: CamPhoto.Lens): Shot {
        val session = requireSession(call)
        if (session.count == 0 && session.access == CameraAccess.ASK_SESSION && !call.isApprovedByOwner) throw cancelled()
        check(session.shot == null)
        val shot = Shot(lens)
        session.shot = shot
        check(session.shots.trySend(shot).isSuccess)
        return shot
    }

    @Synchronized
    fun claim(id: Long): Session? = active()?.takeIf { it.id == id && !it.claimed && it.shot != null }?.also { it.claimed = true }

    fun startDeadline(call: Call) {
        call.photoDeadlineMs = elapsedMs() + CALL_MS
    }

    @Synchronized
    fun commit(call: Call, replace: () -> Unit) {
        requireSession(call)
        if (elapsedMs() >= call.photoDeadlineMs) throw Reasons.fail(Reason.UNAVAILABLE, "Camera request timed out.")
        replace()
    }

    fun recordSaved(call: Call, path: String, jpeg: ByteArray) {
        val stamp = Stamp(jpeg.size, digest(jpeg))
        synchronized(this) {
            val session = current?.takeIf { it.pending === call } ?: return
            session.photos[path] = stamp
            session.count++
            session.lastPhotoMs = elapsedMs()
            session.pending = null
            session.shot = null
        }
    }

    @Synchronized
    fun findSize(session: Session, path: String): Int? =
        if (active() === session) session.photos[path]?.size else null

    fun matches(session: Session, path: String, bytes: ByteArray): Boolean {
        val hash = digest(bytes)
        return synchronized(this) { active() === session && session.photos[path]?.digest.contentEquals(hash) }
    }

    @Synchronized
    fun cancelPending(call: Call) {
        current?.takeIf { it.pending === call }?.let { end(it) }
    }

    @Synchronized
    fun end(session: Session, failure: CommandFailure = cancelled()) {
        if (current !== session) return
        current = null
        session.shot?.result?.completeExceptionally(failure)
        session.shots.close()
        session.ended.complete(Unit)
        session.launchFinished.complete(Unit)
    }

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
    private fun cancelled() = Reasons.fail(Reason.DECLINED, "Photo cancelled.")

    companion object {
        const val IDLE_MS = 5 * 60_000L
        const val CALL_MS = 55_000L
        private const val FIRST_PHOTO_MS = 8_000L
        const val APPROVAL_MS = CALL_MS - FIRST_PHOTO_MS
    }
}
