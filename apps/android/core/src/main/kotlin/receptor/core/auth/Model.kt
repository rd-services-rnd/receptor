package receptor.core.auth

import kotlinx.serialization.Serializable
import receptor.core.agents.PhoneAddition
import kotlinx.serialization.json.JsonObject
import receptor.core.mcp.Principal
import receptor.core.wire.ExecMode

@Serializable
data class OAuthClient(
    val clientId: String,
    val clientName: String,
    val redirectUris: List<String>,
    val secretHash: String? = null,
    val createdAt: Long,
    val metadataDocument: Boolean = false,
    val registration: Registration = Registration.FINISHED,
)

@Serializable
enum class Registration { UNFINISHED, FINISHED }

@Serializable
data class Connection(
    val id: String,
    val clientId: String,
    val clientName: String,
    val redirectUri: String,
    val grant: String,
    val createdAt: Long,
    val lastUsedAt: Long,
    val signedInAt: Long? = null,
    val collectedAt: Long? = null,
    val name: String = clientName,
    val via: String = "",
    val path: SignInPath = SignInPath.Unknown,
    val kind: ConnectionKind = ConnectionKind.OAuth,
) {
    fun principal(execMode: ExecMode) = Principal(id, clientId, name, grant, execMode)
}

@Serializable
data class AuthCode(
    val codeHash: String,
    val connectionId: String,
    val clientId: String,
    val redirectUri: String,
    val codeChallenge: String,
    val resource: String?,
    val expiresAt: Long,
)

@Serializable
data class TokenRecord(
    val tokenHash: String,
    val kind: Kind,
    val connectionId: String,
    val resource: String,
    val expiresAt: Long,
    val replay: RefreshReplay? = null,
    val rotatedFromHash: String? = null,
) {
    enum class Kind { ACCESS, REFRESH, USED_REFRESH, ACCESS_KEY }
}

@Serializable
data class PendingAuthorization(
    val id: String,
    val clientId: String,
    val clientName: String,
    val redirectUri: String,
    val createdAt: Long,
    val match: MatchNumber,
    val phoneName: String? = null,
    @kotlinx.serialization.Transient val reconnect: Connection? = null,
    val approvalDeadlineMs: Long? = null,
    val issuer: String = "",
    val path: SignInPath = SignInPath.Unknown,
    @kotlinx.serialization.Transient val addition: PhoneAddition? = null,
) {
    val numberToMatch: MatchNumber? get() = match.takeIf { addition == null }
}

@Serializable
data class AuthReply(
    val status: Int,
    val body: JsonObject,
    @kotlinx.serialization.SerialName(receptor.core.gateway.DeviceSet.CONNECTION_REF) val connectionRef: String? = null,
)

@Serializable
data class AuthorizeReply(
    val kind: String,
    val pendingId: String? = null,
    val redirect: String? = null,
    val message: String? = null,
    val clientName: String? = null,
    val matchNumber: String? = null,
    @kotlinx.serialization.SerialName(receptor.core.audit.SignInRefusal.HEADER) val refusal: String? = null,
)

interface OAuthStore {
    fun putClient(client: OAuthClient)
    fun client(clientId: String): OAuthClient?
    fun clientCount(): Int
    fun clients(): List<OAuthClient>
    fun deleteClient(clientId: String)

    fun putConnection(connection: Connection)

    fun createSignIn(connection: Connection, code: AuthCode, saveOwnerChoices: (Connection) -> Unit) {
        putConnection(connection)
        saveOwnerChoices(connection)
        putCode(code)
    }

    fun activateReplacement(connection: Connection, issue: () -> AuthReply): AuthReply {
        deleteCodesAndTokens(connection.id)
        putConnection(connection)
        return issue()
    }

    fun replaceSignIn(connection: Connection, code: AuthCode) {
        deleteCodesAndTokens(connection.id)
        putConnection(connection)
        putCode(code)
    }

    fun connection(id: String): Connection?
    fun connectionByGrant(grant: String): Connection?
    fun connections(): List<Connection>
    fun touchConnection(id: String, at: Long)
    fun markSignedIn(id: String, at: Long)
    fun markCollected(id: String, at: Long)

    fun deleteConnection(id: String)
    fun deleteCodesAndTokens(connectionId: String)

    fun putCode(code: AuthCode)

    fun takeCode(codeHash: String): AuthCode?

    fun putToken(token: TokenRecord)
    fun token(tokenHash: String): TokenRecord?
    fun markRefreshUsed(tokenHash: String, replay: RefreshReplay)
    fun deleteExpiredBefore(cutoff: Long)

    fun hasCodeOrUnusedRefreshToken(connectionId: String, now: Long): Boolean
    fun findUnusedRefreshTokenExpiresAt(connectionId: String, now: Long): Long?
}

interface Authority {
    suspend fun register(metadata: JsonObject, source: SignInSource = SignInSource.UNREPORTED): AuthReply

    suspend fun authorize(
        params: Map<String, String>,
        clientMetadata: JsonObject?,
        issuer: String,
        resource: String,
        source: SignInSource,
    ): AuthorizeReply

    suspend fun poll(pendingId: String, issuer: String? = null): AuthorizeReply

    suspend fun token(form: Map<String, String>, basic: Pair<String, String>?, resource: String): AuthReply

    suspend fun check(accessToken: String, resource: String): Principal?

    suspend fun checkDirect(accessToken: String, resource: String): Principal? = check(accessToken, resource)

    suspend fun available(): Boolean = true
}
