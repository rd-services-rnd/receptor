package receptor.core.events

data class WebhookDelivery(val id: String, val timestampSeconds: Long, val body: String, val signature: String)
