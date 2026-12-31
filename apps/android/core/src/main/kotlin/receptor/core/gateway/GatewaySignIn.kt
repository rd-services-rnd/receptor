package receptor.core.gateway

import receptor.core.findWholeNumber
import receptor.core.findText
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.FailureRecorder
import receptor.core.ReceptorJson
import receptor.core.agents.AgentPhonesCalls
import receptor.core.connection.HostedKind
import receptor.core.remote.P256
import receptor.core.wire.RuntimeHeartbeat
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Base64

@JvmInline
value class GatewayGrant private constructor(val value: String) {
    companion object {
        private val SHAPE = Regex("^[A-Za-z0-9_-]{1,128}\\.[0-9a-f]{64}$")

        fun parse(text: String?): GatewayGrant? = text?.takeIf(SHAPE::matches)?.let(::GatewayGrant)
    }
}

sealed interface GatewaySignIn {
    data object None : GatewaySignIn

    data class Started(val verifier: String, val startedAtMs: Long) : GatewaySignIn {
        fun isCurrentAt(nowMs: Long): Boolean = nowMs - startedAtMs in 0 until SIGN_IN_WINDOW_MS
    }

    data class Confirming(
        val grant: GatewayGrant, val verifier: String, val account: GatewayAccount, val startedAtMs: Long, val receivedAtMs: Long,
    ) : GatewaySignIn {
        val endsAtMs: Long get() = minOf(startedAtMs + SIGN_IN_WINDOW_MS, receivedAtMs + CONFIRM_WINDOW_MS)

        fun isCurrentAt(nowMs: Long): Boolean = nowMs in startedAtMs until endsAtMs

        fun toGranted(): Granted = Granted(grant, verifier)
    }

    data class Granted(val grant: GatewayGrant, val verifier: String) : GatewaySignIn

    fun toStored(): String = when (this) {
        None -> ""
        is Started -> buildJsonObject { put(VERIFIER, verifier); put(STARTED_AT_MS, startedAtMs) }.toString()
        is Confirming -> buildJsonObject { put(PENDING_GRANT, grant.value); put(VERIFIER, verifier); put(ACCOUNT, account.value); put(STARTED_AT_MS, startedAtMs); put(RECEIVED_AT_MS, receivedAtMs) }.toString()
        is Granted -> buildJsonObject { put(GRANT, grant.value); put(VERIFIER, verifier) }.toString()
    }

    fun toShellCopy(): String = if (this is Granted) toStored() else ""

    companion object {
        const val ENROL_PAGE_PATH = "/enrol"
        const val APP_SCHEME = "app.receptor.broker"
        const val APP_HOST = "enrol"
        const val VERIFIER_BYTES = 32
        const val SIGN_IN_WINDOW_MS = 30 * 60_000L
        const val CONFIRM_WINDOW_MS = 10 * 60_000L
        const val DECLINED_OUTCOME = "declined"
        const val UNREADABLE_LINK_LOG_EVENT = "Gateway sign-in link refused: the link could not be read"
        private const val CHALLENGE = "challenge"
        private const val GRANT = "grant"
        private const val ENROL_GRANT = "enrolGrant"
        private const val PENDING_GRANT = "pendingGrant"
        private const val ACCOUNT = "account"
        private const val SIGNATURE = "signature"
        private const val VERIFIER = "verifier"
        private const val STARTED_AT_MS = "startedAtMs"
        private const val RECEIVED_AT_MS = "receivedAtMs"
        private val VERIFIER_SHAPE = Regex("^[A-Za-z0-9_-]{43}$")
        private val SIGN_IN_STATES = setOf(RuntimeHeartbeat.HOSTED_OFF, RuntimeHeartbeat.HOSTED_FAILED, RuntimeHeartbeat.HOSTED_GIVEN_UP)

        fun start(verifier: String, nowMs: Long): Started {
            require(VERIFIER_SHAPE.matches(verifier)) { "verifier must be $VERIFIER_BYTES bytes in base64url" }
            return Started(verifier, nowMs)
        }

        fun buildSignInUrl(gatewayBase: String, started: Started): String =
            "${gatewayBase.trimEnd('/')}$ENROL_PAGE_PATH?$CHALLENGE=${buildChallenge(started.verifier)}&${AgentPhonesCalls.JOINS_AGENTS}=true"

        fun buildChallenge(verifier: String): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

        fun isOffered(
            hostedKind: HostedKind,
            hostedState: String,
            hasAddress: Boolean,
            signIn: GatewaySignIn = None,
            isGivingUp: Boolean = false,
        ): Boolean = when {
            isGivingUp -> false
            hostedKind is HostedKind.Gateway -> !hasAddress && hostedState in SIGN_IN_STATES &&
                !(hostedState == RuntimeHeartbeat.HOSTED_OFF && signIn is Granted)
            else -> true
        }

        fun isAppAddress(address: String?): Boolean = address?.startsWith("$APP_SCHEME://$APP_HOST") == true

        fun parseAppAddress(address: String?): GatewayEnrolLink? {
            if (address == null || !isAppAddress(address)) return null
            val uri = findUriOrLetCallerRefuse(address) ?: return null
            if (uri.scheme != APP_SCHEME || uri.host != APP_HOST || uri.rawPath.orEmpty() !in setOf("", "/")) return null
            val query = uri.rawQuery.orEmpty().split('&')
            val grant = GatewayGrant.parse(query.findSingleValue(ENROL_GRANT)) ?: return null
            val account = GatewayAccount.parse(query.findSingleValue(ACCOUNT)) ?: return null
            val signature = P256.findRawSignature(query.findSingleValue(SIGNATURE)) ?: return null
            return GatewayEnrolLink(grant, account, signature)
        }

        private fun findUriOrLetCallerRefuse(address: String): URI? = try {
            URI(address)
        } catch (_: URISyntaxException) {
            null
        }

        private fun List<String>.findSingleValue(name: String): String? =
            filter { it.startsWith("$name=") }.singleOrNull()?.removePrefix("$name=")?.let { URLDecoder.decode(it, Charsets.UTF_8) }

        fun parseStored(text: String?, recordFailure: FailureRecorder): GatewaySignIn {
            if (text.isNullOrEmpty()) return None
            val parsed = runCatching { ReceptorJson.parseToJsonElement(text) as? JsonObject }.getOrNull()?.let(::parseFields)
            if (parsed == null) recordFailure("Gateway sign-in state unreadable")
            return parsed ?: None
        }

        private fun parseFields(fields: JsonObject): GatewaySignIn? {
            val verifier = fields.findText(VERIFIER)?.takeIf(VERIFIER_SHAPE::matches) ?: return null
            return when {
                PENDING_GRANT in fields -> parseConfirming(fields, verifier)
                GRANT in fields -> GatewayGrant.parse(fields.findText(GRANT))?.let { Granted(it, verifier) }
                else -> fields.findWholeNumber(STARTED_AT_MS)?.let { Started(verifier, it) }
            }
        }

        private fun parseConfirming(fields: JsonObject, verifier: String): Confirming? {
            val grant = GatewayGrant.parse(fields.findText(PENDING_GRANT)) ?: return null
            val account = GatewayAccount.parse(fields.findText(ACCOUNT)) ?: return null
            val startedAtMs = fields.findWholeNumber(STARTED_AT_MS) ?: return null
            return Confirming(grant, verifier, account, startedAtMs, receivedAtMs = fields.findWholeNumber(RECEIVED_AT_MS) ?: startedAtMs)
        }
    }
}
