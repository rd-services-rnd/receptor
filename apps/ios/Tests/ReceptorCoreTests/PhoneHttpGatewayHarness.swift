import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

final class RemoteSeqTestStore: RemoteSeqStore, @unchecked Sendable {
    private let lock = NSLock()
    private var stored: String?
    private let isSaveFailing: Bool

    init(stored: String? = nil, isSaveFailing: Bool = false) {
        self.stored = stored
        self.isSaveFailing = isSaveFailing
    }

    func findStoredSeq() -> String? {
        lock.withLock { stored }
    }

    func saveStoredSeq(_ stored: String) throws {
        if isSaveFailing {
            throw RemoteSeqTestError.saveFailed
        }
        lock.withLock { self.stored = stored }
    }
}

enum RemoteSeqTestError: Error {
    case saveFailed
}

final class NarrowingTestBox: @unchecked Sendable {
    private let lock = NSLock()
    private var applied: [RemoteNarrowing] = []

    func append(_ narrowing: RemoteNarrowing) { lock.withLock { applied.append(narrowing) } }
    func list() -> [RemoteNarrowing] { lock.withLock { applied } }
}

struct GatewayTestReply {
    let status: Int
    let headers: [String: JsonValue]
    let body: String
    let end: [String: JsonValue]
}

extension PhoneHttpHarness {
    static let requestId = "0123456789abcdef0123456789abcdef"

    func buildGatewayHandler(
        audit: AuditLog? = nil,
        key: RelayNarrowKey = .notBuiltIn,
        seqStore: RemoteSeqTestStore = RemoteSeqTestStore(),
        applied: NarrowingTestBox = NarrowingTestBox(),
        sessions: AgentSessions? = nil,
        fileLinks: FileLinkAnswers = .noLinks,
        uploads: UploadAnswers = .noLinks
    ) -> PhoneHttpGatewayHandler {
        let state = self.state
        let log = audit ?? AuditLog(store: InMemoryAuditStore(), clock: PhoneHttpTestClock(state: state))
        let narrowings = RemoteNarrowings(
            key: key,
            seqStore: seqStore,
            apply: { narrowing in
                applied.append(narrowing)
                return .applied
            },
            recordFailure: { state.addFailure($0) }
        )
        let dashboard = PhoneHttpDashboardRoutes(
            readActivityPage: { log.readActivityPage($0) },
            narrowings: narrowings,
            recordInputFailure: { state.addFailure($0) }
        )
        return PhoneHttpGatewayHandler(
            router: router,
            base: Self.base,
            dashboard: dashboard,
            sessions: sessions ?? self.sessions,
            fileLinks: fileLinks,
            uploads: uploads
        )
    }

    static func sendThroughGateway(
        _ handler: PhoneHttpGatewayHandler,
        method: String,
        path: String,
        query: [String: String] = [:],
        headers: [String: String] = [:],
        body: String = "",
        bytes: Data? = nil,
        call: DeviceSet.Call = .single,
        phone: EnrolledPhone = .unreadable
    ) async throws -> GatewayTestReply {
        let frames = PhoneHttpFrameBox()
        let request = GatewayInput.Request(
            id: requestId,
            method: method,
            path: path,
            query: query,
            headers: headers,
            body: bytes.map(GatewayBody.binary) ?? .text(body),
            call: call
        )
        let exchange = GatewayExchange(request: request) { frame in
            if case .text(let text) = frame {
                frames.append(text)
            }
        }
        try await handler.handle(request: request, phone: phone, exchange: exchange)
        let objects = try frames.list().map { try #require(try JsonValue.parseData(Data($0.utf8)).objectValue) }
        let head = try #require(objects.first)
        let chunks = objects.dropFirst().compactMap { $0["data"]?.stringValue }
        return GatewayTestReply(
            status: try #require(head["status"]?.intValue),
            headers: head["headers"]?.objectValue ?? [:],
            body: chunks.joined(),
            end: try #require(objects.last { $0[GatewayConstants.frameField] == .string(GatewayFrameType.end.wireName) })
        )
    }

    func signIn() async throws -> String {
        let registered = try await send(
            "POST",
            "/register",
            body: "{\"client_name\":\"Claude\",\"redirect_uris\":[\"\(Self.redirect)\"]}"
        )
        let clientId = try #require(try registered.parseJsonBody()["client_id"]?.stringValue)
        let query = Self.buildForm([
            ("client_id", clientId),
            ("redirect_uri", Self.redirect),
            ("response_type", "code"),
            ("code_challenge", OAuthCrypto.sha256Base64Url(Self.verifier)),
            ("code_challenge_method", "S256"),
            ("resource", "\(Self.base)/mcp"),
        ])
        _ = try await send("GET", "/authorize?\(query)")
        let pending = try #require(state.listPendings().last)
        _ = auth.decide(pendingId: pending.id, approve: true)
        let done = try await send("GET", "/authorize/wait?id=\(AuthServer.formUrlEncode(pending.id))")
        let location = try #require(done.findHeader("Location"))
        let code = try #require(Self.parseLocationQuery(location)["code"])
        let tokens = try await send(
            "POST",
            "/token",
            headers: ["Content-Type": "application/x-www-form-urlencoded"],
            body: Self.buildForm([
                ("grant_type", "authorization_code"),
                ("code", code),
                ("client_id", clientId),
                ("redirect_uri", Self.redirect),
                ("code_verifier", Self.verifier),
                ("resource", "\(Self.base)/mcp"),
            ])
        )
        return try #require(try tokens.parseJsonBody()["access_token"]?.stringValue)
    }
}
