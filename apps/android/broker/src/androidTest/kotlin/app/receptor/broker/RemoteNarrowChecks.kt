package app.receptor.broker

import app.receptor.broker.notify.BrokerNotifications
import app.receptor.broker.remote.BrokerNarrowingDoors
import app.receptor.broker.remote.DbRemoteSeqStore
import app.receptor.broker.remote.RemoteNarrowings
import app.receptor.broker.storage.SqlOAuthStore
import receptor.core.audit.AuditAction
import receptor.core.auth.Connection
import receptor.core.cli.Caller
import receptor.core.Exit
import receptor.core.policy.AgentStatus
import receptor.core.remote.ConnectionRef
import android.app.NotificationManager
import android.os.Process
import receptor.core.wire.GrantPresenter
import receptor.core.wire.Peer
import receptor.core.wire.PeerApp
import receptor.core.wire.RuntimeInstance
import receptor.core.wire.PeerInstance
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import receptor.core.ReceptorJson
import receptor.core.policy.PausedBy
import receptor.core.prefs.StoredKey.Fixed
import receptor.core.remote.NarrowResult
import receptor.core.remote.NarrowStatement
import receptor.core.remote.P256
import receptor.core.remote.P256TestSigner
import receptor.core.remote.RelayNarrowKey
import receptor.core.remote.RelayNarrowTestVector
import receptor.core.remote.RelayPhoneId
import receptor.core.remote.RemoteNarrowing
import receptor.core.remote.SignedNarrowing
import receptor.core.remote.StoredRemoteSeq
import receptor.core.wire.BrokerMethod
import receptor.core.wire.BrokerRequest
import java.security.KeyFactory
import java.security.KeyPair
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

object RemoteNarrowChecks {
    private val phone = RelayPhoneId.parse("0123456789ab")
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"

    suspend fun verify(app: BrokerApp) {
        val touched = listOf(Fixed.REMOTE_SEQ, Fixed.KILLED, Fixed.PAUSED_FROM, Fixed.PAUSED_AT, Fixed.LAST_OPENED)
        val before = touched.associateWith { app.db.find(it) }
        val wasPaused = app.access.isPaused()
        try {
            if (wasPaused) app.resume()
            verifyTheSharedTestKeyReadsAndVerifiesThroughTheBuiltInPath()
            verifyABuildWithoutAKeyAppliesNothing(app)
            verifyAVerifiedPauseIsAppliedOnceAndRecorded(app)
            verifyAnUnreadableStoredSeqRefusesAndIsLeftAlone(app)
            verifyAgentPauseDropsGrantsAndOnlyOwnerResumes(app)
            verifyAPausedAgentNoticeAlertsTheOwner(app)
        } finally {
            if (app.access.isPaused() && !wasPaused) app.resume()
            before.forEach { (key, value) -> StoredKeyRows.restore(app.db, key, value) }
        }
    }

    fun describeVerifyingProviders(): String {
        val spki = Base64.getDecoder().decode(RelayNarrowTestVector.PUBLIC_KEY)
        val keyFactory = KeyFactory.getInstance(P256.KEY_ALGORITHM)
        val verifier = Signature.getInstance(P256.SIGNATURE_ALGORITHM).apply { initVerify(keyFactory.generatePublic(X509EncodedKeySpec(spki))) }
        val generator = P256TestSigner.newKeyPairGenerator()
        val names = listOf(keyFactory.provider.name, verifier.provider.name, generator.provider.name)
        check(KEYSTORE_PROVIDER !in names) { "A P-256 check reached AndroidKeyStore" }
        return "P-256 key factory ${names[0]}, verifier ${names[1]}, test key generator ${names[2]}"
    }

    private fun verifyTheSharedTestKeyReadsAndVerifiesThroughTheBuiltInPath() {
        val vector = RelayNarrowTestVector
        val key = RelayNarrowKey.parse(vector.PUBLIC_KEY)
        check(key is RelayNarrowKey.BuiltIn) { "The shared test key did not read as a built-in key" }
        val statement = NarrowStatement.build(vector.PHONE, vector.SEQ, vector.NARROWING)
        check(statement.toString(Charsets.UTF_8) == vector.STATEMENT)
        val signature = Base64.getUrlDecoder().decode(vector.SIGNATURE)
        check(key.isSignedBy(statement, signature)) { "The shared test signature did not verify" }
        check(!key.isSignedBy(statement, P256TestSigner.toHighS(signature))) { "A high-S signature verified" }
        check(!key.isSignedBy(NarrowStatement.build(vector.PHONE, vector.SEQ + 1, vector.NARROWING), signature)) { "A moved signature verified" }
    }

    private suspend fun verifyABuildWithoutAKeyAppliesNothing(app: BrokerApp) {
        check(BuildConfig.RELAY_NARROW_KEY.isEmpty()) { "Instrumented builds carry no relay key" }
        val relay = newKeyPair()
        val request = BrokerRequest.Narrow(phone, sign(relay, Long.MAX_VALUE / 4096, RemoteNarrowing.Pause))
        val reply = buildFrontShellRpc(app, "remotenarrowcheck").call(BrokerRequest.parse(BrokerMethod.REMOTE_NARROW.key, request.toWire()))
        check(reply == NarrowResult.REFUSED.toWire())
        check(!app.access.isPaused())
    }

    private fun verifyAVerifiedPauseIsAppliedOnceAndRecorded(app: BrokerApp) {
        val relay = newKeyPair()
        val key = RelayNarrowKey.parse(P256TestSigner.toBuiltInText(relay))
        val store = DbRemoteSeqStore(app.db, BrokerLog::recordFailure)
        val narrowings = RemoteNarrowings(key, store, BrokerNarrowingDoors(app), BrokerLog::recordFailure)
        StoredKeyRows.delete(app.db, Fixed.REMOTE_SEQ)
        check(store.getLastApplied() == StoredRemoteSeq.NoneApplied)
        val seq = 1L
        val pause = sign(relay, seq, RemoteNarrowing.Pause)
        check(narrowings.verifyAndApply(phone, pause) == NarrowResult.APPLIED)
        check(app.access.isPaused())
        check(app.access.findPausedBy() == PausedBy.OwnerFrom(PausedBy.DASHBOARD))
        check(app.audit.recent(5).any { it.action == AuditAction.REMOTE_PAUSE.key && it.detail == PausedBy.DASHBOARD })
        check(store.getLastApplied() == StoredRemoteSeq.Applied(seq))
        app.resume()
        check(narrowings.verifyAndApply(phone, pause) == NarrowResult.REFUSED)
        check(!app.access.isPaused())
    }

    private fun verifyAnUnreadableStoredSeqRefusesAndIsLeftAlone(app: BrokerApp) {
        val relay = newKeyPair()
        val key = RelayNarrowKey.parse(P256TestSigner.toBuiltInText(relay))
        val store = DbRemoteSeqStore(app.db, BrokerLog::recordFailure)
        val narrowings = RemoteNarrowings(key, store, BrokerNarrowingDoors(app), BrokerLog::recordFailure)
        val pause = sign(relay, SignedNarrowing.MAX_SEQ, RemoteNarrowing.Pause)
        val rows = listOf("", " ", "0", "-1", "+1", "01", "bad", "1.5", " 12", "12 ", "9007199254740992", "9223372036854775808")
        for (stored in rows) {
            app.db.save(Fixed.REMOTE_SEQ, stored)
            check(store.getLastApplied() == StoredRemoteSeq.Unreadable) { "A malformed remote seq row was read" }
            check(narrowings.verifyAndApply(phone, pause) == NarrowResult.REFUSED)
            check(!app.access.isPaused())
            check(app.db.find(Fixed.REMOTE_SEQ) == stored) { "Refusing a narrowing rewrote the remote seq row" }
        }
    }

    private suspend fun verifyAgentPauseDropsGrantsAndOnlyOwnerResumes(app: BrokerApp) {
        val store = SqlOAuthStore(app.db, app.sandboxes)
        val connection = Connection(app.ids.short(10), "testclient", "Claude", "https://example.test", app.ids.token(24), 0, 0)
        val caller = Caller(connection.id, connection.name, connection.grant)
        val front = PeerInstance(Peer(PeerApp.Front, Process.myUid()), RuntimeInstance.parse("agentpausecheck"))
        store.putConnection(connection)
        try {
            val grant = app.callGrants.create(connection.grant, front, GrantPresenter.Instance(front), 60_000)
            app.sessions.markJobRunning(connection.id, "job", front)
            check(app.agentPauses.pause(connection.id))
            check(app.callGrants.findConnectionGrant(grant) == null)
            check(app.sessions.of(connection.id).runningJobs.isEmpty())
            check(app.audit.recent(1).single().action == AuditAction.AGENT_PAUSE.key)
            val io = RecordingIo()
            check(app.commands.dispatch(listOf("status", "--json"), caller, io) == Exit.OK)
            check(ReceptorJson.parseToJsonElement(io.stdout.toString()).jsonObject[AgentStatus.PAUSED_KEY] == JsonPrimitive(true))

            val relay = newKeyPair()
            val key = RelayNarrowKey.parse(P256TestSigner.toBuiltInText(relay))
            val seq = DbRemoteSeqStore(app.db, BrokerLog::recordFailure)
            app.db.delete(Fixed.REMOTE_SEQ)
            val remote = RemoteNarrowings(key, seq, BrokerNarrowingDoors(app), BrokerLog::recordFailure)
            val pause = RemoteNarrowing.PauseAgent(ConnectionRef.parse(connection.id))
            val lastAudit = app.audit.recent(1).single()
            check(remote.verifyAndApply(phone, sign(relay, 1, pause)) == NarrowResult.APPLIED)
            check(app.audit.recent(1).single() == lastAudit)

            app.agentPauses.resumeFromOwner(connection.id)
            check(!app.agentPauses.isPaused(connection.id))
            check(app.audit.recent(1).single().action == AuditAction.AGENT_RESUME.key)
            check(remote.verifyAndApply(phone, sign(relay, 2, pause)) == NarrowResult.APPLIED)
            check(app.agentPauses.isPaused(connection.id))
            check(app.audit.recent(1).single().action == AuditAction.REMOTE_PAUSE_AGENT.key)
        } finally {
            store.deleteConnection(connection.id)
            app.sessions.forget(connection.id)
        }
        check(!app.agentPauses.isPaused(connection.id))
    }

    private fun verifyAPausedAgentNoticeAlertsTheOwner(app: BrokerApp) {
        BrokerNotifications.createChannels(app)
        val notice = BrokerNotifications.buildAgentPaused(app, "paused-agent", "Claude")
        val channel = app.getSystemService(NotificationManager::class.java).getNotificationChannel(notice.channelId)
        check(channel.importance >= NotificationManager.IMPORTANCE_DEFAULT) { "a paused agent's notice is silent" }
    }

    private fun newKeyPair(): KeyPair = P256TestSigner.newKeyPair()

    private fun sign(pair: KeyPair, seq: Long, narrowing: RemoteNarrowing): SignedNarrowing = P256TestSigner.sign(pair, phone, seq, narrowing)
}
