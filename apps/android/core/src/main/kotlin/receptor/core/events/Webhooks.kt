package receptor.core.events

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Clock
import receptor.core.Ids
import receptor.core.ReceptorJson
import java.time.Instant
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object Webhooks {
    fun newSecret(fillBytes: (ByteArray) -> Unit): String = "whsec_" + Base64.getEncoder().encodeToString(ByteArray(32).also(fillBytes))

    fun newId(ids: Ids): String = "msg_" + ids.token(16)

    fun sign(secret: String, id: String, timestampSeconds: Long, body: String): String {
        val key = Base64.getDecoder().decode(secret.removePrefix("whsec_"))
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }
        return "v1," + Base64.getEncoder().encodeToString(mac.doFinal("$id.$timestampSeconds.$body".toByteArray()))
    }

    fun buildDelivery(secret: String, event: JsonObject, ids: Ids, clock: Clock): WebhookDelivery {
        val nowMs = clock.now()
        val body = ReceptorJson.encodeToString(JsonObject.serializer(), buildJsonObject {
            put("type", (event["type"] as? JsonPrimitive)?.content ?: "event")
            put("timestamp", Instant.ofEpochMilli(nowMs).toString())
            put("data", event)
        })
        val id = newId(ids)
        val timestampSeconds = nowMs / 1000
        return WebhookDelivery(id, timestampSeconds, body, sign(secret, id, timestampSeconds, body))
    }
}
