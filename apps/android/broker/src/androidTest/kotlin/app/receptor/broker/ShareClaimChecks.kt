package app.receptor.broker

import app.receptor.broker.connection.BrokerRpc
import app.receptor.broker.storage.SqlOAuthStore
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.audit.AuditAction
import receptor.core.files.LinkKind
import receptor.core.wire.BrokerRequest

object ShareClaimChecks {
    private const val ACTOR = "boundary-test"
    private const val PATH = "/data/local/tmp/boundary-share-claim.txt"
    private const val TTL_MS = 60_000L
    private const val RECENT_ENTRIES = 50

    suspend fun verify(app: BrokerApp): Int {
        app.createTestConnection(ACTOR)
        val rpc = buildFrontShellRpc(app, "shareclaimcheck")
        val onceLink = app.links.create(LinkKind.Known.SHARE, PATH, null, TTL_MS, true, 0, ACTOR)
        val repeatLink = app.links.create(LinkKind.Known.SHARE, PATH, null, TTL_MS, false, 0, ACTOR)
        try {
            val downloadsBefore = countDownloads(app)
            check(peek(rpc, onceLink.token).isLink() && peek(rpc, onceLink.token).isLink()) { "a peek used up a once-only link" }
            check(countDownloads(app) == downloadsBefore) { "a peek recorded a download" }

            check(claim(rpc, onceLink.token).isLink()) { "the claim of a live once-only link was refused" }
            check(countDownloads(app) == downloadsBefore + 1) { "the claim didn't record exactly one download" }
            check(peek(rpc, onceLink.token) is JsonNull && claim(rpc, onceLink.token) is JsonNull) { "a claimed once-only link stayed usable" }

            check(claim(rpc, repeatLink.token).isLink() && claim(rpc, repeatLink.token).isLink()) { "a claim used up a link that works more than once" }
            check(countDownloads(app) == downloadsBefore + 3) { "each claim of a repeating link didn't record a download" }
        } finally {
            SqlOAuthStore(app.db, app.sandboxes).deleteConnection(ACTOR)
        }
        return 3
    }

    private suspend fun peek(rpc: BrokerRpc, token: String) = rpc.call(BrokerRequest.Share(token, claim = false))

    private suspend fun claim(rpc: BrokerRpc, token: String) = rpc.call(BrokerRequest.Share(token, claim = true))

    private fun JsonElement.isLink() = this is JsonObject && this["path"]?.jsonPrimitive?.content == PATH

    private fun countDownloads(app: BrokerApp) =
        app.audit.recent(RECENT_ENTRIES, ACTOR).count { it.action == AuditAction.FILES_DOWNLOAD.key && it.detail == PATH }
}
