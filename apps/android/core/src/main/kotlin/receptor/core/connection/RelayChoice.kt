package receptor.core.connection

import receptor.core.FailureRecorder
import receptor.core.gateway.GatewayAccount
import receptor.core.prefs.StoredKey
import receptor.core.remote.RelayNarrowKey
import receptor.core.sha256
import receptor.core.toHex
import java.util.Base64

class RelayChoice private constructor(
    val gateway: String,
    val controlHost: String,
    val signingKey: RelayNarrowKey,
    val sequenceKey: StoredKey,
) {
    fun findOwnServerHost(): String? = controlHost.takeIf { gateway != RECEPTOR_GATEWAY }

    fun hasSeparateAccounts(account: GatewayAccount?): Boolean {
        val host = findOwnServerHost() ?: return true
        return account != null && !account.value.equals("$ONLY_ACCOUNT_NAME@$host", ignoreCase = true)
    }

    companion object {
        const val RECEPTOR_GATEWAY = "https://mcp.receptor.sh"
        private const val ONLY_ACCOUNT_NAME = "owner"
        private const val RECEPTOR_CONTROL = "api.receptorrelay.com"

        fun parseStored(stored: String?, receptorKey: String, recordFailure: FailureRecorder): RelayChoice {
            if (stored == null) return receptor(receptorKey)
            val origin = PublicOrigin.findDirect(stored.substringBefore('\n'), recordFailure)
            if (origin != null && stored.startsWith(origin.base + "\n")) {
                try {
                    return parseIndependent(origin, stored.substringAfter('\n'), receptorKey)
                } catch (_: IllegalArgumentException) {
                    recordFailure("Invalid stored relay key or host")
                }
            } else {
                recordFailure("Invalid stored relay address")
            }
            return RelayChoice(RECEPTOR_GATEWAY, RECEPTOR_CONTROL, RelayNarrowKey.Unreadable, StoredKey.Fixed.REMOTE_SEQ)
        }

        private fun receptor(publicKey: String) = RelayChoice(
            RECEPTOR_GATEWAY,
            RECEPTOR_CONTROL,
            RelayNarrowKey.parse(publicKey),
            StoredKey.Fixed.REMOTE_SEQ,
        )

        fun parseIndependent(origin: PublicOrigin, publicKey: String, receptorKey: String): RelayChoice {
            require(origin.base != RECEPTOR_GATEWAY && origin.host != RECEPTOR_CONTROL)
            require(publicKey != receptorKey)
            val key = RelayNarrowKey.parse(publicKey)
            require(key is RelayNarrowKey.BuiltIn)
            val digest = sha256(Base64.getDecoder().decode(publicKey)).toHex()
            return RelayChoice(origin.base, origin.host, key, StoredKey.RelaySequence(digest))
        }
    }
}
