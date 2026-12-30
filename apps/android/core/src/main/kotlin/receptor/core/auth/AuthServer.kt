package receptor.core.auth

import receptor.core.audit.AuditAction
import receptor.core.history.History
import receptor.core.audit.SignInRefusal
import receptor.core.audit.SignInRefusal.Authorization
import receptor.core.audit.AuditRateLimit
import receptor.core.audit.TokenRefusal
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import receptor.core.connection.PublicOrigin
import receptor.core.policy.AgentMode
import java.util.concurrent.TimeUnit
import receptor.core.Clock
import receptor.core.Ids
import receptor.core.mcp.Principal
import receptor.core.wire.ExecMode
import receptor.core.secretEquals
import receptor.core.sha256Hex
import java.net.URLEncoder

class AuthServer(
    private val store: OAuthStore,
    private val clock: Clock,
    private val onPending: (PendingAuthorization) -> Unit,
    private val gate: () -> String? = { null },
    private val log: (AuditAction, String, String) -> Unit = { _, _, _ -> },
    private val ids: Ids,
    private val recordInputFailure: (String) -> Unit,
    private val pairing: PairingWindow,
    private val isThisPhonePairingOpen: () -> Boolean = { false },
    private val findExecMode: (connectionId: String) -> ExecMode = { ExecMode.RECEPTOR },
    private val acceptsPublicIssuer: (String) -> Boolean = { true },
    history: History = History.None,
    private val pollWaitMs: Long = DEFAULT_POLL_WAIT_MS,
) : Authority {

    private val signInLock = Any()
    private val signIns = PendingSignIns(clock, signInLock, pollWaitMs, log)

    private val tokens = TokenIssuer(store, ids, signIns, recordInputFailure, history)

    private fun createRefusalLimit() = AuditRateLimit(TOKEN_REFUSALS_RECORDED_PER_MINUTE, 60_000L, clock)

    private val tokenRefusals = createRefusalLimit()
    private val signInRefusals = createRefusalLimit()

    private fun isPairingOpen(source: SignInSource) =
        pairing.isOpen() || (SignInPath.build(source) == SignInPath.ThisPhone && isThisPhonePairingOpen())

    override suspend fun register(metadata: JsonObject, source: SignInSource): AuthReply =
        register(RegistrationInput.parse(metadata, recordInputFailure), source)

    private fun register(parsed: RegistrationInput, source: SignInSource): AuthReply {
        synchronized(signInLock) {
            gate()?.let { return oauthError(403, "access_denied", it) }
            if (!isPairingOpen(source)) return oauthError(403, "access_denied", PAIRING_CLOSED)
            val now = clock.now()
            deleteUnfinishedRegistrations(now)
            if (store.clientCount() >= MAX_CLIENTS) {
                return oauthError(400, "invalid_client_metadata", "Too many registered clients; remove some on the phone")
            }
            val input = when (parsed) {
                is RegistrationInput.Refused -> return parsed.reply
                is RegistrationInput.Client -> parsed
            }
            val redirects = input.redirectUris
            val authMethod = input.authMethod
            val name = input.name
            val secret = if (authMethod == "none") null else ids.token()
            val client = OAuthClient(
                clientId = "rc_" + ids.token(16),
                clientName = name,
                redirectUris = redirects,
                secretHash = secret?.let(::sha256Hex),
                createdAt = now,
                registration = Registration.UNFINISHED,
            )
            store.putClient(client)
            return AuthReply(201, buildJsonObject {
                put("client_id", client.clientId)
                put("client_id_issued_at", now / 1000)
                secret?.let {
                    put("client_secret", it)
                    put("client_secret_expires_at", 0)
                }
                put("client_name", name)
                put("redirect_uris", JsonArray(redirects.map(::JsonPrimitive)))
                put("grant_types", JsonArray(listOf(JsonPrimitive("authorization_code"), JsonPrimitive("refresh_token"))))
                put("response_types", JsonArray(listOf(JsonPrimitive("code"))))
                put("token_endpoint_auth_method", authMethod)
            })
        }
    }

    override suspend fun authorize(
        params: Map<String, String>,
        clientMetadata: JsonObject?,
        issuer: String,
        resource: String,
        source: SignInSource,
    ): AuthorizeReply {
        val needsMetadata = clientMetadata == null && ClientIdInput.parse(params["client_id"]) is ClientIdInput.MetadataUrl
        return authorize(AuthorizationInput.parse(params, clientMetadata, resource, recordInputFailure), issuer, source, needsMetadata)
    }

    private fun refuse(reason: Authorization, reply: AuthorizeReply): AuthorizeReply {
        if (signInRefusals.admit()) log(AuditAction.SIGNIN_REFUSED, reason.name.lowercase(), SignInRefusal.OUTCOME)
        return reply.copy(refusal = reason.wire)
    }

    private fun authorize(input: AuthorizationInput, issuer: String, source: SignInSource, needsMetadata: Boolean): AuthorizeReply {
        val approval = source.approval
        if (approval == null && !source.isFromOwner && (source == SignInSource.GATEWAY || !isPairingOpen(source))) return refuse(Authorization.PAIRING_CLOSED, pageError(PAIRING_CLOSED))
        if (source == SignInSource.PUBLIC && !acceptsPublicIssuer(issuer)) return refuse(Authorization.PAIRING_CLOSED, pageError(PAIRING_CLOSED))
        if (approval != null && input.state != approval.id) return refuse(Authorization.APPROVAL_MISMATCH, pageError(INCOMPLETE_LINK))
        if (approval != null && approval.ttlMs !in 1L..APPROVAL_TIMEOUT_MS) return refuse(Authorization.APPROVAL_EXPIRED, pageError(INCOMPLETE_LINK))
        val route = if (approval == null && !source.isFromOwner) source else SignInSource.GATEWAY
        val reference = input.client ?: return refuse(Authorization.CLIENT_UNREADABLE, pageError(INCOMPLETE_LINK))
        if (needsMetadata) {
            if (gate() != null) return refuse(Authorization.PAUSED, pageError(APP_NOT_SET_UP))
            return pageError(APP_NOT_SET_UP)
        }
        val client = synchronized(signInLock) { resolveAndStoreClient(reference) }
            ?: return refuse(Authorization.CLIENT_UNREADABLE, pageError(APP_NOT_SET_UP))
        val requestedRedirect = input.redirectUri ?: client.redirectUris.singleOrNull()?.let { OAuthUriInput.parse(it, recordInputFailure) }
            ?: return refuse(Authorization.CLIENT_UNREADABLE, pageError(INCOMPLETE_LINK))
        val redirect = requestedRedirect.value
        if (!client.redirectUris.any { redirectMatches(it, requestedRedirect, recordInputFailure) }) {
            return refuse(Authorization.APPROVAL_MISMATCH, pageError(RETURN_ADDRESS_CHANGED))
        }
        val state = input.state
        fun fail(code: String, description: String) =
            AuthorizeReply("redirect", redirect = errorRedirect(redirect, code, description, state, issuer))

        gate()?.let { return refuse(Authorization.PAUSED, fail("access_denied", it)) }
        val request = when (val parsed = input.request) {
            is AuthorizationRequest.Refused -> return refuse(Authorization.APPROVAL_MISMATCH, fail(parsed.code, parsed.description))
            is AuthorizationRequest.Challenge -> parsed
        }
        val info = synchronized(signInLock) {
            if (source == SignInSource.PUBLIC && !acceptsPublicIssuer(issuer)) return refuse(Authorization.PAIRING_CLOSED, pageError(PAIRING_CLOSED))
            val now = clock.now()
            signIns.deleteOver(now)
            if (approval != null && signIns.listAll().any { it.state == approval.id }) return refuse(Authorization.APPROVAL_MISMATCH, pageError(PAIRING_CLOSED))
            if (signIns.isFullFor(route, now)) return refuse(Authorization.TOO_MANY_WAITING, fail("temporarily_unavailable", TOO_MANY_WAITING))
            PendingAuthorization(
                id = ids.token(18),
                clientId = client.clientId,
                clientName = ClientName.parse(client.clientName) ?: client.clientId,
                redirectUri = redirect,
                createdAt = now,
                match = MatchNumber.build(ids),
                issuer = issuer,
                path = SignInPath.build(route),
                phoneName = approval?.name,
                approvalDeadlineMs = now + (approval?.ttlMs ?: APPROVAL_TIMEOUT_MS),
                addition = source.addition,
            ).let { pending ->
                pending.copy(reconnect = SignInTargets.resolve(pending, store.connections(), approval?.connectionRef))
            }.also { signIns.create(PendingSignIn(it, state, request.value, request.resource, issuer, route)) }
        }
        onPending(info)
        return AuthorizeReply("pending", pendingId = info.id, clientName = info.clientName, matchNumber = info.numberToMatch?.answer)
    }

    override suspend fun poll(pendingId: String, issuer: String?): AuthorizeReply = signIns.poll(pendingId, issuer)

    fun decide(
        pendingId: String,
        approve: Boolean,
        name: String? = null,
        via: String = "",
        target: SignInTarget = SignInTarget.NewAgent,
        saveOwnerChoices: (Connection) -> Unit = {},
    ): Connection? {
        synchronized(signInLock) {
            val p = signIns.find(pendingId) ?: return null
            if (p.isDecided()) return null
            val now = clock.now()
            if (!approve || gate() != null || p.isApprovalExpired(now)) {
                decline(p, now)
                return null
            }
            val kept = p.info.reconnect
            val selected = kept?.let { SignInTarget.Replace(it.id) } ?: target
            val connection = SignInConnection.find(p.info, selected, store, ::isSignedIn, ids, createGrant(), name, via, now)
            if (connection == null) {
                decline(p, now)
                return null
            }
            store.client(p.info.clientId)?.takeIf { it.registration == Registration.UNFINISHED }?.let {
                store.putClient(it.copy(registration = Registration.FINISHED))
            }
            val code = ids.token()
            val decision = SignInDecision(p.buildCodeReply(code), SignInDecision.Outcome.APPROVED, now, approved = connection)
            val authCode = p.buildCode(code, connection, decision.expiresAtMs)
            when {
                kept != null && p.source == SignInSource.GATEWAY ->
                    decision.replacement = StagedReplacement(authCode, kept.grant, connection)
                selected == SignInTarget.NewAgent -> store.createSignIn(connection, authCode, saveOwnerChoices)
                else -> {
                    val previous = store.connection(connection.id)
                    store.replaceSignIn(connection, authCode)
                    endings.recordEnded(previous)
                }
            }
            p.decide(decision)
            return connection
        }
    }

    private fun decline(p: PendingSignIn, now: Long) {
        p.decide(SignInDecision(p.buildDeniedReply("Declined on the phone"), SignInDecision.Outcome.DECLINED, now))
    }

    override suspend fun token(form: Map<String, String>, basic: Pair<String, String>?, resource: String): AuthReply {
        if (AccessKey.appearsIn(form) ||
            basic?.let { AccessKey.appearsIn(it.first) || AccessKey.appearsIn(it.second) } == true
        ) return oauthError(400, "invalid_grant", "Invalid credentials")
        val input = TokenInput.parse(form, basic, resource)
        val reply = tokenReply(input, resource)
        val grant = input.grantName
        val client = input.clientId?.let(store::client)?.clientName ?: "unknown client"
        val err = (reply.body["error_description"] as? JsonPrimitive)?.contentOrNull
        if (reply.status in 200..299) {
            if (grant == "authorization_code") log(AuditAction.SIGNIN_TOKEN, "$client: sign-in finished", "ok")
        } else if (err == TokenErrors.REFRESH_REUSED || signInRefusals.admit()) {
            log(AuditAction.SIGNIN_TOKEN, SignInRefusal.build(client, grant, err ?: reply.status.toString()), SignInRefusal.OUTCOME)
        }
        return reply
    }

    private fun tokenReply(input: TokenInput, resource: String): AuthReply {
        gate()?.let { return oauthError(503, "temporarily_unavailable", it) }
        val clientId = input.clientId ?: return oauthError(401, "invalid_client", "Missing client_id")
        val client = store.client(clientId) ?: return oauthError(401, "invalid_client", "Unknown client")
        client.secretHash?.let { hash ->
            val secret = input.secret
            if (secret == null || !secretEquals(sha256Hex(secret), hash)) {
                return oauthError(401, "invalid_client", "Bad client secret")
            }
        }
        if (!input.isResourceAllowed) return oauthError(400, "invalid_target", "Unknown resource")
        val now = clock.now()
        store.deleteExpiredBefore(now - EXPIRED_TOKENS_KEPT_MS)
        return synchronized(signInLock) { tokens.redeem(input.grant, clientId, resource, now) }
    }

    fun createAccessKey(
        origin: PublicOrigin,
        name: String,
        mode: AgentMode = AgentMode.READ_ONLY,
        lifetime: AccessKey.Lifetime = AccessKey.Lifetime.DEFAULT,
        save: (() -> Connection) -> Connection?,
    ): AccessKey? = synchronized(signInLock) {
        if (gate() != null || !AccessKey.isModeAllowed(mode)) return null
        val label = ClientName.parse(name) ?: return null
        val secret = AccessKey.PREFIX + ids.token()
        val hash = sha256Hex(secret)
        val now = clock.now()
        val id = ids.short(8)
        val connection = save {
            check(store.connection(id) == null && store.token(hash) == null)
            val created = Connection(
                id, "key_$id", label, "", createGrant(), now, now, signedInAt = now,
                path = SignInPath.WebAddress, kind = ConnectionKind.Key(mode.key, hash),
            )
            val expiresAt = now + TimeUnit.DAYS.toMillis(lifetime.days.toLong())
            store.putConnection(created)
            store.putToken(TokenRecord(hash, TokenRecord.Kind.ACCESS_KEY, id, "${origin.base}/mcp", expiresAt))
            created
        } ?: return null
        AccessKey(connection, secret)
    }

    override suspend fun checkDirect(accessToken: String, resource: String): Principal? {
        if (!AccessKey.appearsIn(accessToken)) return check(accessToken, resource)
        return synchronized(signInLock) {
            if (gate() != null) return null
            val record = store.token(sha256Hex(accessToken)) ?: return null
            if (record.kind != TokenRecord.Kind.ACCESS_KEY || record.resource != resource || record.expiresAt <= clock.now()) return null
            val connection = store.connection(record.connectionId) ?: return null
            val kind = connection.kind as? ConnectionKind.Key ?: return null
            if (kind.hash != record.tokenHash || connection.path != SignInPath.WebAddress) return null
            connection.principal(findExecMode(connection.id))
        }
    }

    override suspend fun check(accessToken: String, resource: String): Principal? = synchronized(signInLock) {
        if (gate() != null) return null
        val record = store.token(sha256Hex(accessToken))?.takeIf { it.kind == TokenRecord.Kind.ACCESS }
            ?: return recordTokenRefusalWithinRateLimit(TokenRefusal.UnknownToken)
        val now = clock.now()
        if (record.expiresAt < now) return null
        val connection = store.connection(record.connectionId) ?: return recordTokenRefusalWithinRateLimit(TokenRefusal.UnknownToken)
        if (!sameResource(record.resource, resource)) return recordTokenRefusalWithinRateLimit(TokenRefusal.OtherAddress(connection.name))
        record.rotatedFromHash?.let { tokens.endReplayOnFirstUse(record, it) }
        return connection.principal(findExecMode(connection.id))
    }

    fun recordCallUse(connectionId: String): Connection? = receptor.core.connect.SignInCollection.recordUse(connectionId, store, clock.now())

    private fun recordTokenRefusalWithinRateLimit(refusal: TokenRefusal): Principal? {
        if (tokenRefusals.admit()) log(AuditAction.TOKEN_REFUSED, refusal.detail, refusal.outcome)
        return null
    }

    fun connectionForGrant(grant: String): Connection? =
        if (gate() != null) null else store.connectionByGrant(grant)?.takeIf { (it.kind == ConnectionKind.OAuth && it.path != SignInPath.ReceptorAddress) || isSignedIn(it.id) }

    fun findConnectionIdForGrantEvenWhenClosed(grant: String): String? = store.connectionByGrant(grant)?.id

    private val endings = GrantEndings(store, signIns, signInLock, log)

    fun recordCollected(ready: Set<receptor.core.remote.ConnectionRef>): List<Connection> = receptor.core.connect.SignInCollection.record(ready, store, clock.now())

    fun signOut(ref: String) = endings.signOut(ref)

    fun applyToCurrentConnection(ref: String, apply: (String) -> Boolean) = endings.applyToCurrentConnection(ref, apply)

    fun revoke(connectionId: String) = endings.revoke(connectionId)

    fun acknowledgeAndListEnded(sent: Set<receptor.core.remote.ConnectionRef>) = endings.acknowledgeAndListEnded(sent)

    fun update(connectionId: String, change: (Connection) -> Connection): Connection? {
        val c = store.connection(connectionId) ?: return null
        val updated = change(c).copy(id = c.id, grant = c.grant, clientId = c.clientId)
        store.putConnection(updated)
        return updated
    }

    override suspend fun available(): Boolean = gate() == null

    fun connection(id: String): Connection? = if (gate() != null) null else store.connection(id)

    fun findApproved(pendingId: String): Connection? = signIns.find(pendingId)?.findDecision()?.approved

    fun connections(): List<Connection> = store.connections().sortedBy { it.createdAt }

    fun isSignedIn(connectionId: String): Boolean = when (val kind = store.connection(connectionId)?.kind) {
        is ConnectionKind.Key -> findKeyExpiryMs(kind) != null
        ConnectionKind.OAuth -> store.hasCodeOrUnusedRefreshToken(connectionId, clock.now())
        null -> false
    }

    fun findKeyExpiryMs(key: ConnectionKind.Key): Long? = store.token(key.hash)?.expiresAt?.takeIf { it > clock.now() }

    fun findUnfinishedSignIn(sinceMs: Long, isAwaited: (SignInPath) -> Boolean): Connection? =
        synchronized(signInLock) { signIns.findUnfinished(sinceMs, isAwaited, store::connection) }

    fun findRefreshExpiresAt(connectionId: String): Long? = store.findUnusedRefreshTokenExpiresAt(connectionId, clock.now())

    private fun createGrant() = "rg_" + ids.token()

    fun changeWebAddress(saveAndSignOut: (() -> List<Connection>) -> Unit): List<String> = synchronized(signInLock) {
        saveAndSignOut {
            store.connections().filter { it.path == SignInPath.WebAddress }.onEach {
                store.deleteCodesAndTokens(it.id)
                store.putConnection(it.copy(grant = createGrant()))
            }
        }
        val now = clock.now()
        signIns.listAll().filter { it.source == SignInSource.PUBLIC && !it.isDecided() }.map {
            decline(it, now)
            it.info.id
        }
    }

    fun revokeAll() {
        synchronized(signInLock) {
            store.connections().forEach { revoke(it.id) }
            val now = clock.now()
            signIns.listAll().forEach { it.decide(SignInDecision(it.buildDeniedReply("Access switched off on the phone"), SignInDecision.Outcome.DECLINED, now)) }
        }
    }

    private fun resolveAndStoreClient(reference: ClientReference): OAuthClient? = when (reference) {
        is ClientReference.Registered -> store.client(reference.id)
        ClientReference.Unknown -> null
        is ClientReference.Metadata -> storeMetadataClient(reference)
    }

    private fun storeMetadataClient(reference: ClientReference.Metadata): OAuthClient {
        val now = clock.now()
        deleteUnfinishedRegistrations(now)
        val existing = store.client(reference.id)
        val firstSeen = existing?.takeIf { it.registration == Registration.UNFINISHED }?.createdAt ?: now
        return OAuthClient(
            reference.id, reference.name, reference.redirectUris, null, firstSeen, metadataDocument = true,
            registration = existing?.registration ?: Registration.UNFINISHED,
        ).also(store::putClient)
    }

    private fun deleteUnfinishedRegistrations(now: Long) {
        val inUse = store.connections().map { it.clientId }.toSet() +
            signIns.listClientIdsInUse(now)
        UnfinishedRegistrations.listToDelete(store.clients(), inUse, now).forEach { store.deleteClient(it.clientId) }
    }

    companion object {
        const val ACCESS_TTL_MS = 15 * 60_000L
        const val REFRESH_TTL_MS = 30L * 24 * 3600_000
        const val EXPIRED_TOKENS_KEPT_MS = REFRESH_TTL_MS
        const val CODE_TTL_MS = 2 * 60_000L
        const val APPROVAL_TIMEOUT_MS = 3 * 60_000L
        const val DEFAULT_POLL_WAIT_MS = 15_000L
        const val TOO_MANY_WAITING = "Too many sign-ins waiting on the phone"
        const val MAX_CLIENTS = 200
        const val TOKEN_REFUSALS_RECORDED_PER_MINUTE = 6
        const val PAIRING_CLOSED = "Open Receptor on your phone and tap Connect an agent, then try again."
        const val INCOMPLETE_LINK = "This sign-in link is incomplete. Start again from your app."
        const val APP_NOT_SET_UP = "This app isn't set up to connect to this phone. Remove Receptor from your app and add it again."
        const val RETURN_ADDRESS_CHANGED = "This app's sign-in doesn't match how it was set up. Remove Receptor from your app and add it again."

        fun oauthError(status: Int, error: String, description: String) = AuthReply(status, buildJsonObject {
            put("error", error)
            put("error_description", description)
        })

        fun redirectMatches(registered: String, requested: OAuthUriInput, recordInputFailure: (String) -> Unit): Boolean {
            if (registered == requested.value) return true
            val a = OAuthUriInput.parse(registered, recordInputFailure)
            if (a is OAuthUriInput.Invalid) return false
            return a.matchesRedirect(requested)
        }

        fun pageError(message: String) = AuthorizeReply("error", message = message)

        fun sameResource(a: String, b: String) = a.trimEnd('/') == b.trimEnd('/')

        fun buildRedirect(base: String, params: Map<String, String>): String {
            val query = params.entries.joinToString("&") { (k, v) ->
                URLEncoder.encode(k, Charsets.UTF_8) + "=" + URLEncoder.encode(v, Charsets.UTF_8)
            }
            return base + (if ('?' in base) "&" else "?") + query
        }

        internal fun errorRedirect(base: String, error: String, description: String, state: String?, issuer: String) =
            buildRedirect(base, buildMap {
                put("error", error)
                put("error_description", description)
                state?.let { put("state", it) }
                put("iss", issuer)
            })
    }
}
