package receptor.core.remote

import receptor.core.gateway.GatewayAccount
import receptor.core.gateway.GatewayGrant

object EnrolStatement {
    private const val PURPOSE = "enrol"

    fun build(challenge: String, grant: GatewayGrant, account: GatewayAccount): ByteArray =
        RelayStatement.build(PURPOSE, challenge, grant.value, account.value)
}
