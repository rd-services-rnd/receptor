import Foundation

extension PhoneHttpRouter {
    static let pausedRetryAfterSeconds = 60
    static let pausedDescription = "Receptor is paused on the phone"
    static let signInDescription = "Sign in with OAuth; approval happens on the phone"
    static let progressUnsentEvent = "MCP progress message unsent"
    private static let bearerPrefix = "bearer "
    private static let acceptHeader = "Accept"

    func answerMcp(_ request: PhoneHttpRequest, base: String, onSignedInCall: SignedInCallHandler) async throws -> PhoneHttpAnswer {
        let token = Self.findBearerToken(request.findHeader("Authorization"))
        let principal: Principal? = if let token {
            await authority.check(accessToken: token, resource: Self.buildResource(base: base))
        } else {
            nil
        }
        if principal == nil, token != nil, !(await authority.available()) {
            return .whole(try .json(
                status: 503,
                body: [
                    "error": .string("temporarily_unavailable"),
                    "error_description": .string(Self.pausedDescription),
                ],
                headers: ["Retry-After": String(Self.pausedRetryAfterSeconds)]
            ))
        }
        guard let principal else {
            return .whole(try Self.buildUnauthorized(base: base, hasToken: token != nil))
        }
        await onSignedInCall(principal)
        guard request.bodySizeBytes <= GatewayBodyLimit.mcp.maxBytes else {
            return .whole(.buildTooLarge())
        }
        switch mcp.parse(body: request.toBodyText(), header: request.findHeader) {
        case .fail(let reply):
            return .whole(try Self.buildMcpResponse(reply))
        case .ok(let parsed):
            guard mcp.streams(parsed), Self.acceptsEventStream(request) else {
                return .whole(try Self.buildMcpResponse(try await mcp.execute(parsed, principal: principal)))
            }
            return .eventStream(buildMcpEventStream(parsed, principal: principal))
        }
    }

    private func buildMcpEventStream(_ parsed: ParsedRequest, principal: Principal) -> PhoneHttpEventStream {
        let mcp = self.mcp
        let recordFailure = self.recordFailure
        return PhoneHttpEventStream { send in
            let reply = try await mcp.execute(parsed, principal: principal) { json in
                do {
                    try await send(json)
                } catch {
                    recordFailure(Self.progressUnsentEvent)
                }
            }
            if let body = reply.body {
                try await send(body)
            }
        }
    }

    static func acceptsEventStream(_ request: PhoneHttpRequest) -> Bool {
        request.findHeader(acceptHeader)?.contains(GatewayHttpReplyConstants.eventStreamContentType) ?? false
    }

    public static func buildUnauthorized(base: String, hasToken: Bool) throws -> PhoneHttpResponse {
        let metadata = base + PhoneHttpRoute.protectedResourceForMcp.path
        let challenge = "Bearer resource_metadata=\"\(metadata)\"" + (hasToken ? ", error=\"invalid_token\"" : "")
        return try .json(
            status: 401,
            body: [
                "error": .string(hasToken ? "invalid_token" : "unauthorized"),
                "error_description": .string(signInDescription),
            ],
            headers: ["WWW-Authenticate": challenge]
        )
    }

    static func findBearerToken(_ header: String?) -> String? {
        guard let header, header.lowercased().hasPrefix(bearerPrefix) else {
            return nil
        }
        return String(header.dropFirst(bearerPrefix.count)).trimmingCharacters(in: .whitespaces)
    }

    private static func buildMcpResponse(_ reply: McpReply) throws -> PhoneHttpResponse {
        guard let body = reply.body else {
            return .empty(status: reply.status)
        }
        return try .json(status: reply.status, body: body)
    }
}
