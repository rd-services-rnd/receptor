package receptor.core.wire

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal object LinkClaimWire {
    const val TOKEN = "token"
    const val CLAIM = "claim"

    fun buildParams(token: String, claim: Boolean): JsonObject = buildJsonObject {
        put(TOKEN, token)
        put(CLAIM, claim.toString())
    }

    fun parseClaim(method: BrokerMethod, raw: String?): Boolean =
        requireNotNull(raw?.toBooleanStrictOrNull()) { "${method.key} without claim" }
}
