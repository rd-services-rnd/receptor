import Foundation

extension AuthServer {
    func findRegistrationRefusalSync() -> AuthReply? {
        if let blocked = gate() {
            return Self.oauthError(status: 403, error: "access_denied", description: blocked)
        }
        guard pairing.isOpen() else {
            return Self.oauthError(status: 403, error: "access_denied", description: Self.pairingClosed)
        }
        return nil
    }

    func registerSync(_ parsed: RegistrationInput) -> AuthReply {
        signInLock.withLock {
            if let refusal = findRegistrationRefusalSync() {
                return refusal
            }
            let nowMs = clock.nowMs()
            deleteUnfinishedRegistrations(nowMs: nowMs)
            if store.countClients() >= Self.maxClients {
                return Self.oauthError(
                    status: 400,
                    error: "invalid_client_metadata",
                    description: "Too many registered clients; remove some on the phone"
                )
            }
            let redirects: [String]
            let authMethod: String
            let name: String
            switch parsed {
            case .refused(let reply):
                return reply
            case .client(let parsedRedirects, let parsedMethod, let parsedName):
                redirects = parsedRedirects
                authMethod = parsedMethod
                name = parsedName
            }
            let secret = authMethod == "none" ? nil : ids.token()
            let client = OAuthClient(
                clientId: "rc_" + ids.token(bytes: 16),
                clientName: name,
                redirectUris: redirects,
                secretHash: secret.map(OAuthCrypto.sha256Hex),
                createdAt: nowMs,
                registration: .unfinished
            )
            store.saveClient(client)
            var body: [String: JsonValue] = [
                "client_id": .string(client.clientId),
                "client_id_issued_at": .int(nowMs / 1000),
                "client_name": .string(name),
                "redirect_uris": .array(redirects.map(JsonValue.string)),
                "grant_types": .array([.string("authorization_code"), .string("refresh_token")]),
                "response_types": .array([.string("code")]),
                "token_endpoint_auth_method": .string(authMethod),
            ]
            if let secret {
                body["client_secret"] = .string(secret)
                body["client_secret_expires_at"] = .int(0)
            }
            return AuthReply(status: 201, body: body)
        }
    }

    func authorizeSync(input: AuthorizationInput, issuer: String, source: SignInSource, approval: NamedApproval?) -> AuthorizeReply {
        if let approval {
            guard source == .gateway, input.state == approval.id, approval.isCurrent else {
                return Self.pageError(Self.incompleteLink)
            }
        } else if source != .ownPhone, !pairing.isOpen() {
            return Self.pageError(Self.pairingClosed)
        }
        guard let reference = input.client else {
            return Self.pageError(Self.incompleteLink)
        }
        guard let client = signInLock.withLock({ resolveAndStoreClient(reference) }) else {
            return Self.pageError(Self.appNotSetUp)
        }
        let fallbackRedirect: OAuthUriInput? = client.redirectUris.count == 1
            ? OAuthUriInput.parse(client.redirectUris[0], recordInputFailure: recordInputFailure)
            : nil
        guard let requestedRedirect = input.redirectUri ?? fallbackRedirect else {
            return Self.pageError(Self.incompleteLink)
        }
        let redirect = requestedRedirect.value
        let matchesAny = client.redirectUris.contains {
            Self.redirectMatches($0, requested: requestedRedirect, recordInputFailure: recordInputFailure)
        }
        guard requestedRedirect.isRedirectAllowed, matchesAny else {
            return Self.pageError(Self.returnAddressChanged)
        }
        let state = input.state
        func fail(_ code: String, _ description: String) -> AuthorizeReply {
            AuthorizeReply(
                kind: "redirect",
                redirect: Self.errorRedirect(
                    base: redirect,
                    error: code,
                    description: description,
                    state: state,
                    issuer: issuer
                )
            )
        }
        if let blocked = gate() {
            return fail("access_denied", blocked)
        }
        let challenge: String
        let challengeResource: String
        switch input.request {
        case .refused(let code, let description):
            return fail(code, description)
        case .challenge(let value, let resource):
            challenge = value
            challengeResource = resource
        }
        enum PendingCreation {
            case pending(PendingAuthorization)
            case failure(AuthorizeReply)
        }
        let created: PendingCreation = signInLock.withLock {
            let nowMs = clock.nowMs()
            signIns.deleteOver(nowMs: nowMs)
            if let approval {
                guard approval.isCurrent, !Task.isCancelled,
                      !signIns.listAll().contains(where: { $0.state == approval.id }) else {
                    return .failure(Self.pageError(Self.incompleteLink))
                }
                if signIns.listAll().contains(where: { $0.isAwaitingOwner(nowMs: nowMs) }) {
                    return .failure(Self.pageError(Self.tooManyWaiting))
                }
            } else if signIns.listAll().contains(where: { $0.info.phoneName != nil && $0.isAwaitingOwner(nowMs: nowMs) }) {
                return .failure(fail("temporarily_unavailable", Self.tooManyWaiting))
            }
            if signIns.isFullFor(source: source, nowMs: nowMs) {
                return .failure(fail("temporarily_unavailable", Self.tooManyWaiting))
            }
            let info = PendingAuthorization(
                id: ids.token(bytes: 18),
                clientId: client.clientId,
                clientName: ClientName.parse(client.clientName) ?? client.clientId,
                redirectUri: redirect,
                createdAt: nowMs,
                match: MatchNumber.build(ids: ids),
                issuer: issuer,
                path: SignInPath.build(source: source),
                phoneName: approval?.name,
                expiresAtMs: approval.map { nowMs + $0.ttlMs },
                isStartedHere: source == .ownPhone
            )
            let pending = PendingSignIn(
                info: info,
                state: state,
                codeChallenge: challenge,
                resource: challengeResource,
                issuer: issuer,
                source: source,
                connectionRef: approval?.connectionRef
            )
            signIns.create(pending)
            return .pending(info)
        }
        switch created {
        case .failure(let reply):
            return reply
        case .pending(let info):
            onPending(info)
            return AuthorizeReply(
                kind: "pending",
                pendingId: info.id,
                clientName: info.clientName,
                matchNumber: info.match.answer
            )
        }
    }

    func tokenReply(input: TokenInput, resource: String) -> AuthReply {
        if let blocked = gate() {
            return Self.oauthError(status: 503, error: "temporarily_unavailable", description: blocked)
        }
        guard let clientId = input.clientId else {
            return Self.oauthError(status: 401, error: "invalid_client", description: "Missing client_id")
        }
        guard let client = store.findClient(clientId: clientId) else {
            return Self.oauthError(status: 401, error: "invalid_client", description: "Unknown client")
        }
        if let hash = client.secretHash {
            guard let secret = input.secret, OAuthCrypto.secretEquals(OAuthCrypto.sha256Hex(secret), hash) else {
                return Self.oauthError(status: 401, error: "invalid_client", description: "Bad client secret")
            }
        }
        guard input.isResourceAllowed else {
            return Self.oauthError(status: 400, error: "invalid_target", description: "Unknown resource")
        }
        let nowMs = clock.nowMs()
        store.deleteExpired(nowMs: nowMs)
        return tokens.redeem(grant: input.grant, clientId: clientId, resource: resource, nowMs: nowMs)
    }
}
