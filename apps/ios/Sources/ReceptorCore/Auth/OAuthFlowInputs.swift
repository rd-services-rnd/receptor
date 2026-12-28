import Foundation

public enum ClientReference: Equatable, Sendable {
    case registered(id: String)
    case metadata(id: String, name: String, redirectUris: [String])
    case unknown

    public static func parse(
        clientId: String,
        metadata: [String: JsonValue]?,
        recordInputFailure: (String) -> Void
    ) -> ClientReference {
        switch ClientIdInput.parse(clientId) {
        case .registered(let id):
            return .registered(id: id)
        case .metadataUrl:
            break
        case .missing:
            return .unknown
        }
        guard let metadata, metadata.oauthText("client_id") == clientId,
              let host = OAuthUriInput.parse(clientId, recordInputFailure: recordInputFailure).host else {
            return .unknown
        }
        let redirects = metadata.oauthRedirectUris
            .map { OAuthUriInput.parse($0, recordInputFailure: recordInputFailure) }
            .filter(\.isRedirectAllowed)
        guard !redirects.isEmpty else {
            return .unknown
        }
        let name = ClientName.parse(metadata.oauthText("client_name")) ?? host
        return .metadata(id: clientId, name: name, redirectUris: redirects.map(\.value))
    }
}

public enum AuthorizationRequest: Equatable, Sendable {
    case refused(code: String, description: String)
    case challenge(value: String, resource: String)

    public static func parse(params: [String: String], resource: String) -> AuthorizationRequest {
        guard params["response_type"] == "code" else {
            return .refused(code: "unsupported_response_type", description: "Only response_type=code is supported")
        }
        guard let challenge = params["code_challenge"] else {
            return .refused(code: "invalid_request", description: "PKCE code_challenge is required")
        }
        guard (params["code_challenge_method"] ?? "plain") == "S256" else {
            return .refused(code: "invalid_request", description: "code_challenge_method must be S256")
        }
        if let askedResource = params["resource"], !AuthServer.sameResource(askedResource, resource) {
            return .refused(code: "invalid_target", description: "Unknown resource: \(askedResource)")
        }
        return .challenge(value: challenge, resource: resource)
    }
}

public struct AuthorizationInput: Equatable, Sendable {
    public let client: ClientReference?
    public let redirectUri: OAuthUriInput?
    public let state: String?
    public let request: AuthorizationRequest

    public static func parse(
        params: [String: String],
        metadata: [String: JsonValue]?,
        resource: String,
        recordInputFailure: (String) -> Void
    ) -> AuthorizationInput {
        AuthorizationInput(
            client: params["client_id"].map {
                ClientReference.parse(clientId: $0, metadata: metadata, recordInputFailure: recordInputFailure)
            },
            redirectUri: params["redirect_uri"].map {
                OAuthUriInput.parse($0, recordInputFailure: recordInputFailure)
            },
            state: params["state"],
            request: AuthorizationRequest.parse(params: params, resource: resource)
        )
    }
}

public enum CodeVerifier: Equatable, Sendable {
    case missing
    case challenge(hash: String)

    public static func parse(_ value: String?) -> CodeVerifier {
        guard let value else {
            return .missing
        }
        return .challenge(hash: OAuthCrypto.sha256Base64Url(value))
    }
}

public enum OAuthGrantType: String, CaseIterable, Sendable {
    case authorizationCode = "authorization_code"
    case refreshToken = "refresh_token"

    static func find(_ name: String?) -> OAuthGrantType? {
        name.flatMap(OAuthGrantType.init(rawValue:))
    }
}

public enum TokenGrant: Equatable, Sendable {
    case refused(AuthReply)
    case code(code: String, redirectUri: String?, verifier: CodeVerifier)
    case refresh(token: String)

    public static func parse(_ form: [String: String]) -> TokenGrant {
        switch OAuthGrantType.find(form["grant_type"]) {
        case .authorizationCode:
            guard let code = form["code"] else {
                return refused("invalid_request", "Missing code")
            }
            return .code(
                code: code,
                redirectUri: form["redirect_uri"],
                verifier: CodeVerifier.parse(form["code_verifier"])
            )
        case .refreshToken:
            guard let refreshToken = form["refresh_token"] else {
                return refused("invalid_request", "Missing refresh_token")
            }
            return .refresh(token: refreshToken)
        case nil:
            return refused("unsupported_grant_type", "Use authorization_code or refresh_token")
        }
    }

    private static func refused(_ code: String, _ description: String) -> TokenGrant {
        .refused(AuthServer.oauthError(status: 400, error: code, description: description))
    }
}

public struct TokenInput: Equatable, Sendable {
    public let clientId: String?
    public let secret: String?
    public let isResourceAllowed: Bool
    public let grantType: OAuthGrantType?
    public let grant: TokenGrant

    public static func parse(
        form: [String: String],
        basic: (String, String)?,
        resource: String
    ) -> TokenInput {
        TokenInput(
            clientId: basic?.0 ?? form["client_id"],
            secret: basic?.1 ?? form["client_secret"],
            isResourceAllowed: form["resource"].map { AuthServer.sameResource($0, resource) } ?? true,
            grantType: OAuthGrantType.find(form["grant_type"]),
            grant: TokenGrant.parse(form)
        )
    }
}

public enum TokenErrors {
    public static let codeInvalid = "Code is invalid, used or expired"
    public static let connectionRevoked = "Connection was revoked"
    public static let refreshInvalid = "Refresh token is invalid"
    public static let refreshInvalidOrExpired = "Refresh token is invalid or expired"
    public static let refreshReused = "Refresh token was reused; connection revoked"
    static let pkceFailed = "PKCE verification failed"
    public static let issuedElsewhere = "This was issued for another address"
}
