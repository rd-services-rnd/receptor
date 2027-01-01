import Foundation

public final class PhoneHttpGatewayHandler: GatewayRequestHandler {
    private let router: PhoneHttpRouter
    private let base: String
    private let dashboard: PhoneHttpDashboardRoutes
    private let sessions: AgentSessions
    private let fileLinks: FileLinkAnswers
    private let uploads: UploadAnswers

    public init(
        router: PhoneHttpRouter,
        base: String,
        dashboard: PhoneHttpDashboardRoutes,
        sessions: AgentSessions,
        fileLinks: FileLinkAnswers,
        uploads: UploadAnswers
    ) {
        self.router = router
        self.base = base
        self.dashboard = dashboard
        self.sessions = sessions
        self.fileLinks = fileLinks
        self.uploads = uploads
    }

    public func handle(
        request: GatewayInput.Request,
        phone: EnrolledPhone,
        exchange: GatewayExchange
    ) async throws {
        guard !(await router.isBlocked()) else {
            try await exchange.respond(.empty(status: PhoneHttpRouter.notFoundStatus))
            return
        }
        if let match = FileLinkPath.find(method: request.method, path: request.path) {
            return try await answerFileLink(match, exchange: exchange)
        }
        switch GatewayPath.find(method: request.method, path: request.path) {
        case .activity:
            try await dashboard.answerActivity(exchange)
        case .narrow:
            try await dashboard.answerNarrow(phone: phone, exchange: exchange)
        case .mcp, .authorize, .authorizeWait, .token, .health, nil:
            try await answerThroughRouter(request, exchange: exchange)
        }
    }

    private func answerFileLink(_ match: FileLinkMatch, exchange: GatewayExchange) async throws {
        switch match.route {
        case .download:
            try await fileLinks.answerDownload(token: match.token, exchange: exchange)
        case .uploadPage:
            try await uploads.answerPage(token: match.token, exchange: exchange)
        case .uploadPost, .uploadPut:
            try await uploads.answerUpload(token: match.token, name: match.name, exchange: exchange)
        }
    }

    private func answerThroughRouter(_ request: GatewayInput.Request, exchange: GatewayExchange) async throws {
        let sessions = self.sessions
        let answer = await router.answer(PhoneHttpRequest.build(gateway: request), base: base) { principal in
            await exchange.beginDeviceCall(principal: principal, sessions: sessions)
        }
        switch answer {
        case .whole(let response):
            try await exchange.respond(Self.toGatewayReply(response))
        case .eventStream(let stream):
            try await exchange.respondEventStream { send in
                try await stream.run(send)
            }
        }
    }

    public static func toGatewayReply(_ response: PhoneHttpResponse) -> GatewayHttpReply {
        if response.status == PhoneHttpResponse.redirectStatus,
           let location = response.findHeader(PhoneHttpResponse.locationHeader) {
            return .redirect(location: location)
        }
        guard let contentType = response.findHeader(PhoneHttpResponse.contentTypeHeader) else {
            return .empty(status: response.status)
        }
        var headers = response.headers
        headers[PhoneHttpResponse.contentTypeHeader] = nil
        return .text(status: response.status, contentType: contentType, body: response.toBodyText(), headers: headers)
    }
}
