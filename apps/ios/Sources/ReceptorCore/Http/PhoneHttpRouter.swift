import Foundation

public typealias SignedInCallHandler = @Sendable (Principal) async -> Void

public final class PhoneHttpRouter: Sendable {
    public static let notFoundStatus = 404
    public static let failedStatus = 500
    public static let methodNotAllowedStatus = 405
    public static let mcpInBrowserText =
        "This address is for your AI app, not a browser.\nTo connect the app to your phone, add this address to it.\n"
    public static let healthTakesNoQueryText = "This connection health request takes no query."
    public static let noStoreHeaders = ["Cache-Control": "no-store", "Pragma": "no-cache"]

    let isBlocked: @Sendable () async -> Bool
    let mcp: McpServer
    let authority: any Authority
    let readHealth: @Sendable () async -> [String: JsonValue]
    let metadata: ClientMetadataFetch
    let recordInputFailure: FailureRecorder
    let recordFailure: FailureRecorder

    public init(
        isBlocked: @escaping @Sendable () async -> Bool = { false },
        mcp: McpServer,
        authority: any Authority,
        readHealth: @escaping @Sendable () async -> [String: JsonValue],
        metadata: ClientMetadataFetch,
        recordInputFailure: @escaping FailureRecorder,
        recordFailure: @escaping FailureRecorder
    ) {
        self.isBlocked = isBlocked
        self.mcp = mcp
        self.authority = authority
        self.readHealth = readHealth
        self.metadata = metadata
        self.recordInputFailure = recordInputFailure
        self.recordFailure = recordFailure
    }

    public func handle(_ request: PhoneHttpRequest, base: String) async -> PhoneHttpResponse {
        switch await answer(request, base: base) {
        case .whole(let response):
            return response
        case .eventStream(let stream):
            do {
                return try await stream.collectWhole()
            } catch {
                return buildFailed()
            }
        }
    }

    public func answer(
        _ request: PhoneHttpRequest,
        base: String,
        onSignedInCall: @escaping SignedInCallHandler = { _ in }
    ) async -> PhoneHttpAnswer {
        do {
            guard !(await isBlocked()), let route = PhoneHttpRoute.find(method: request.method, path: request.path) else {
                return .whole(.text(status: Self.notFoundStatus, body: GatewayHttpReplyConstants.notFoundText))
            }
            return try await answer(route, request: request, base: base, onSignedInCall: onSignedInCall)
        } catch {
            return .whole(buildFailed())
        }
    }

    private func buildFailed() -> PhoneHttpResponse {
        recordFailure("Phone HTTP request failed")
        return .text(status: Self.failedStatus, body: GatewayHttpReplyConstants.failedText)
    }

    private func answer(
        _ route: PhoneHttpRoute,
        request: PhoneHttpRequest,
        base: String,
        onSignedInCall: SignedInCallHandler
    ) async throws -> PhoneHttpAnswer {
        switch route {
        case .home:
            return .whole(.text(status: 200, body: Self.buildHomeText(base: base)))
        case .mcp:
            return try await answerMcp(request, base: base, onSignedInCall: onSignedInCall)
        case .mcpInBrowser:
            return .whole(.text(status: Self.methodNotAllowedStatus, body: Self.mcpInBrowserText, headers: ["Allow": "POST"]))
        case .protectedResource, .protectedResourceForMcp:
            return .whole(try .json(status: 200, body: Self.buildProtectedResource(base: base)))
        case .authorizationServer, .authorizationServerForMcp, .openIdConfiguration:
            return .whole(try .json(status: 200, body: Self.buildAuthorizationServer(base: base)))
        case .register:
            return .whole(try await answerRegister(request))
        case .authorize:
            return .whole(await answerAuthorize(request, base: base))
        case .authorizeWait:
            return .whole(await answerAuthorizeWait(request))
        case .token:
            return .whole(try await answerToken(request, base: base))
        case .health:
            return .whole(try await answerHealth(request))
        }
    }

    private func answerHealth(_ request: PhoneHttpRequest) async throws -> PhoneHttpResponse {
        guard request.query.isEmpty else {
            recordInputFailure("Invalid connection health request")
            return .text(status: 400, body: Self.healthTakesNoQueryText, headers: Self.noStoreHeaders)
        }
        return try .json(status: 200, body: await readHealth(), headers: Self.noStoreHeaders)
    }

    static func buildResource(base: String) -> String {
        base + GatewayPath.mcp.path
    }

    public static func buildHomeText(base: String) -> String {
        "This is Receptor on your phone.\nTo connect an app, add this address to it:\n\(buildResource(base: base))\n"
    }

    public static func buildProtectedResource(base: String) -> [String: JsonValue] {
        [
            "resource": .string(buildResource(base: base)),
            "authorization_servers": .array([.string(base)]),
            "bearer_methods_supported": .array([.string("header")]),
            "resource_name": .string("Receptor"),
        ]
    }

    public static func buildAuthorizationServer(base: String) -> [String: JsonValue] {
        [
            "issuer": .string(base),
            "authorization_endpoint": .string(base + PhoneHttpRoute.authorize.path),
            "token_endpoint": .string(base + PhoneHttpRoute.token.path),
            "registration_endpoint": .string(base + PhoneHttpRoute.register.path),
            "response_types_supported": .array([.string("code")]),
            "grant_types_supported": .array([.string("authorization_code"), .string("refresh_token")]),
            "code_challenge_methods_supported": .array([.string("S256")]),
            "token_endpoint_auth_methods_supported": .array(
                [.string("none"), .string("client_secret_post"), .string("client_secret_basic")]
            ),
            "client_id_metadata_document_supported": .bool(true),
            "authorization_response_iss_parameter_supported": .bool(true),
        ]
    }
}
