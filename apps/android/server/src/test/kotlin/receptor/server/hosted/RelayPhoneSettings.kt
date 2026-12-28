package receptor.server.hosted

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.ReceptorJson
import receptor.core.gateway.HostedEnrolment
import receptor.core.gateway.PhoneSocketHeaders
import receptor.core.remote.RelayNarrowKey
import java.net.URI

internal class RelayPhoneSettings(
    val control: String,
    val gateway: String,
    val enrolment: HostedEnrolment,
    val narrowKey: RelayNarrowKey,
    val socketHeaders: PhoneSocketHeaders,
    val clientDocuments: Map<String, JsonObject>,
) {
    val controlUri: URI get() = URI(control)
    val gatewayHost: String get() = URI(gateway).host

    companion object {
        const val CONTROL = "RELAY_PHONE_CONTROL"
        const val GATEWAY = "RELAY_PHONE_GATEWAY"
        const val NAME = "RELAY_PHONE_NAME"
        const val VERSION = "RELAY_PHONE_VERSION"
        const val NARROW_KEY = "RELAY_PHONE_NARROW_KEY"
        const val ENROLMENT_ID = "RELAY_PHONE_ENROLMENT_ID"
        const val ENROLMENT_SECRET = "RELAY_PHONE_ENROLMENT_SECRET"
        const val CLIENT_DOCUMENTS = "RELAY_PHONE_CLIENT_DOCUMENTS"
        private const val DEFAULT_VERSION = "0.3.0-jvm"
        private const val CLIENT_ID = "client_id"

        fun parse(environment: Map<String, String>): RelayPhoneSettings {
            fun get(name: String) = requireNotNull(environment[name]?.takeIf(String::isNotBlank)) { "$name is not set" }
            val control = parseLoopbackOrigin(CONTROL, get(CONTROL))
            val gateway = parseLoopbackOrigin(GATEWAY, get(GATEWAY))
            val key = RelayNarrowKey.parse(get(NARROW_KEY))
            require(key is RelayNarrowKey.BuiltIn) { "$NARROW_KEY is not one P-256 public key, SPKI DER in base64" }
            return RelayPhoneSettings(
                control = control,
                gateway = gateway,
                enrolment = HostedEnrolment(control.removePrefix("https://"), get(ENROLMENT_ID), get(ENROLMENT_SECRET), URI(gateway).host),
                narrowKey = key,
                socketHeaders = PhoneSocketHeaders.of(environment[VERSION] ?: DEFAULT_VERSION, get(NAME)),
                clientDocuments = parseClientDocuments(environment[CLIENT_DOCUMENTS] ?: "[]"),
            )
        }

        private fun parseLoopbackOrigin(name: String, value: String): String {
            val uri = URI(value.trim().trimEnd('/'))
            require(uri.scheme in setOf("http", "https") && uri.rawPath.isNullOrEmpty()) { "$name is not an origin" }
            require(LoopbackRelay.isLoopbackName(uri.host)) { "$name must be localhost, a name under .localhost or 127.0.0.1" }
            return uri.toString()
        }

        private fun parseClientDocuments(text: String): Map<String, JsonObject> =
            ReceptorJson.parseToJsonElement(text).jsonArray.map { it.jsonObject }.associateBy { it.getValue(CLIENT_ID).jsonPrimitive.content }
    }
}
