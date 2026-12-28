package receptor.core.wire

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.Ids
import receptor.core.findText
import receptor.core.findWholeNumber
import receptor.core.auth.CallGrants
import receptor.core.cli.TriggerInput
import receptor.core.events.WebhookDelivery
import receptor.core.events.Webhooks
import receptor.core.net.SitePattern
import receptor.core.net.SitePatternResult
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot

sealed interface TriggerRun {
    val id: String
    val triggerId: String
    val name: String

    fun toJson(): JsonObject

    class Script(
        override val id: String,
        override val triggerId: String,
        override val name: String,
        val command: String,
        val timeoutS: Int,
        val callGrant: String,
        val slot: SandboxSlot,
        val event: JsonObject,
    ) : TriggerRun {
        override fun toJson() = buildJsonObject {
            put("id", id); put("trigger", triggerId); put("name", name); put("action", ACTION_RUN)
            put("target", command); put("timeout_s", timeoutS); put("call_grant", callGrant); put(SLOT, slot.key); put("event", event)
        }
    }

    class Webhook(
        override val id: String,
        override val triggerId: String,
        override val name: String,
        val url: String,
        val delivery: WebhookDelivery,
        val allowedSite: SitePattern? = null,
    ) : TriggerRun {
        override fun toJson() = buildJsonObject {
            put("id", id); put("trigger", triggerId); put("name", name); put("action", ACTION_WEBHOOK); put("target", url)
            put("webhook_id", delivery.id); put("webhook_timestamp", delivery.timestampSeconds)
            put("webhook_signature", delivery.signature); put("body", delivery.body)
            allowedSite?.let { put(ALLOWED_SITE, it.canonical) }
        }
    }

    companion object {
        private const val ACTION_RUN = TriggerInput.Action.RUN
        private const val ACTION_WEBHOOK = TriggerInput.Action.WEBHOOK
        private const val SLOT = SandboxAccess.SLOT
        private const val ALLOWED_SITE = "allowed_site"

        fun create(
            id: String,
            triggerId: String,
            name: String,
            action: String,
            target: String,
            timeoutS: Int,
            secret: String?,
            event: JsonObject,
            connectionGrant: String,
            requester: PeerInstance,
            sandbox: SandboxAssignment?,
            grants: CallGrants,
            ids: Ids,
            clock: Clock,
            allowedSite: SitePattern? = null,
        ): TriggerRun = when (action) {
            ACTION_RUN -> {
                val assigned = requireNotNull(sandbox) { "script trigger without a sandbox" }
                val grant = grants.create(connectionGrant, requester, GrantPresenter.AnyInstanceOf(assigned.peer, assigned.id), CallGrants.lifetimeMs(timeoutS))
                Script(id, triggerId, name, target, timeoutS, grant, assigned.slot, event)
            }
            ACTION_WEBHOOK -> Webhook(id, triggerId, name, target,
                Webhooks.buildDelivery(secret ?: throw IllegalArgumentException("webhook trigger without a secret"), event, ids, clock), allowedSite)
            else -> throw IllegalArgumentException("unknown trigger action $action")
        }

        private fun parseSite(text: String): SitePattern =
            (SitePattern.parse(text) as? SitePatternResult.Valid)?.pattern ?: throw IllegalArgumentException("trigger run with a bad $ALLOWED_SITE")

        fun parse(run: JsonObject): TriggerRun {
            fun text(key: String) = run.findText(key) ?: throw IllegalArgumentException("trigger run without $key")
            fun number(key: String) = run.findWholeNumber(key) ?: throw IllegalArgumentException("trigger run with a bad $key")
            fun positive(key: String) = run.findWholeNumber(key)?.takeIf { it in 1..Int.MAX_VALUE }?.toInt() ?: throw IllegalArgumentException("trigger run with a bad $key")
            return when (val action = text("action")) {
                ACTION_RUN -> Script(text("id"), text("trigger"), text("name"), text("target"), positive("timeout_s"), text("call_grant"),
                    SandboxSlot.findByKey(text(SLOT)) ?: throw IllegalArgumentException("trigger run with a bad slot"),
                    run["event"] as? JsonObject ?: JsonObject(emptyMap()))
                ACTION_WEBHOOK -> Webhook(text("id"), text("trigger"), text("name"), text("target"),
                    WebhookDelivery(text("webhook_id"), number("webhook_timestamp"), text("body"), text("webhook_signature")),
                    run.findText(ALLOWED_SITE)?.let(::parseSite))
                else -> throw IllegalArgumentException("unknown trigger action $action")
            }
        }
    }
}
