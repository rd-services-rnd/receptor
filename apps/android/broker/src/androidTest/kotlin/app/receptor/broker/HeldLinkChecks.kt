package app.receptor.broker

import app.receptor.broker.connection.InProcessBrokerTransport
import app.receptor.broker.remote.BrokerNarrowingDoors
import app.receptor.broker.storage.SqlOAuthStore
import kotlinx.serialization.json.JsonObject
import receptor.core.audit.AuditAction
import receptor.core.auth.AuthCode
import receptor.core.auth.AuthReply
import receptor.core.auth.Connection
import receptor.core.auth.SignInPath
import receptor.core.auth.hostedRef
import receptor.core.files.LinkKind
import receptor.core.remote.ConnectionRef
import receptor.server.files.BrokerFileLinks

object HeldLinkChecks {
    private const val ACTOR = "link-test"
    private const val OTHER = "other-link-test"
    private const val PATH = "/data/local/tmp/link.txt"
    private const val TTL_MS = 60_000L

    suspend fun verify(app: BrokerApp): Int {
        val store = SqlOAuthStore(app.db, app.sandboxes)
        val served = BrokerFileLinks(InProcessBrokerTransport(app)) { error(it) }
        fun create(kind: LinkKind.Known, id: String) = app.links.create(kind, PATH, null, TTL_MS, false, 100, id).token
        suspend fun verifyEnding(end: (Connection) -> Unit) {
            val connection = Connection(ACTOR, ACTOR, "Test", "", app.ids.token(), 0, 0, path = SignInPath.ReceptorAddress)
            store.putConnection(connection)
            val share = create(LinkKind.Known.SHARE, ACTOR)
            val upload = create(LinkKind.Known.UPLOAD, ACTOR)
            check(served.peekShare(share) != null && served.peekUpload(upload) != null)
            val before = app.audit.recent(1).firstOrNull()?.seq ?: 0
            end(connection)
            val download = served.claimShare(share)
            val target = served.claimUpload(upload)
            check(download == null && target == null) { "Ended access still served a file link" }
            check(served.peekShare(share) == null && served.peekUpload(upload) == null)
            check(app.audit.recent(20).count { it.seq > before && it.action == AuditAction.FILES_ENDED.key && it.detail == connection.name } == 1)
            check(app.activity.lines(20).any { it.seq > before && it.sentence == app.getString(R.string.feed_files_ended, connection.name) })
        }
        store.putConnection(Connection(OTHER, OTHER, "Other", "", app.ids.token(), 0, 0))
        try {
            val otherShare = create(LinkKind.Known.SHARE, OTHER)
            val otherUpload = create(LinkKind.Known.UPLOAD, OTHER)
            verifyEnding { BrokerNarrowingDoors(app).signOut(ConnectionRef.parse(it.hostedRef())) }
            verifyEnding {
                check(app.agentPauses.pause(it.id))
                app.agentPauses.resumeFromOwner(it.id)
            }
            verifyEnding {
                val replacement = it.copy(grant = app.ids.token())
                store.replaceSignIn(replacement, AuthCode(app.ids.token(), it.id, it.clientId, "", "", null, app.clock.now() + TTL_MS))
            }
            verifyEnding {
                store.activateReplacement(it.copy(grant = app.ids.token())) { AuthReply(200, JsonObject(emptyMap())) }
            }
            verifyEnding { check(app.disconnect(it.id)) }
            check(served.claimShare(otherShare) != null && served.claimUpload(otherUpload) != null)
        } finally {
            store.deleteConnection(ACTOR)
            store.deleteConnection(OTHER)
        }
        return 5
    }
}
