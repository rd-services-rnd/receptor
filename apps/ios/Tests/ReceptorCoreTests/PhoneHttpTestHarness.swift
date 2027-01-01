import Foundation
import ReceptorProtocol
@testable import ReceptorCore

final class PhoneHttpTestState: @unchecked Sendable {
    private let lock = NSLock()
    private var nowMs: Int64 = 1_000_000
    private var gateReason: String?
    private var pendings: [PendingAuthorization] = []
    private var argvs: [[String]] = []
    private var viewedPaths: [String] = []
    private var failures: [String] = []
    private var auditLines: [String] = []
    private var onRun: (@Sendable (String) -> Void)?
    private var exitCode = ExitCode.ok

    func advance(by ms: Int64) { lock.withLock { nowMs += ms } }
    func currentNow() -> Int64 { lock.withLock { nowMs } }
    func setGate(_ reason: String?) { lock.withLock { gateReason = reason } }
    func currentGate() -> String? { lock.withLock { gateReason } }
    func addPending(_ pending: PendingAuthorization) { lock.withLock { pendings.append(pending) } }
    func listPendings() -> [PendingAuthorization] { lock.withLock { pendings } }
    func addArgv(_ argv: [String]) { lock.withLock { argvs.append(argv) } }
    func listArgvs() -> [[String]] { lock.withLock { argvs } }
    func addViewedPath(_ path: String) { lock.withLock { viewedPaths.append(path) } }
    func listViewedPaths() -> [String] { lock.withLock { viewedPaths } }
    func addFailure(_ message: String) { lock.withLock { failures.append(message) } }
    func listFailures() -> [String] { lock.withLock { failures } }
    func addAuditLine(_ line: String) { lock.withLock { auditLines.append(line) } }
    func listAuditLines() -> [String] { lock.withLock { auditLines } }
    func setOnRun(_ handler: @escaping @Sendable (String) -> Void) { lock.withLock { onRun = handler } }
    func findOnRun() -> (@Sendable (String) -> Void)? { lock.withLock { onRun } }
    func setExitCode(_ code: ExitCode) { lock.withLock { exitCode = code } }
    func currentExitCode() -> ExitCode { lock.withLock { exitCode } }
}

struct PhoneHttpTestClock: Clock {
    let state: PhoneHttpTestState
    func nowMs() -> Int64 { state.currentNow() }
}

extension ReadMarks {
    static let unused = ReadMarks(sessions: AgentSessions(instanceId: "unused"), clock: SystemClock())
}

struct PhoneHttpTestRunner: ReceptorCommandRunner {
    let state: PhoneHttpTestState

    func run(argv: [String], stdin: String?, input: ExecInput, context: ToolContext) async throws -> ToolResult {
        state.addArgv(argv)
        state.findOnRun()?(context.principal.connectionId)
        await context.progress(PhoneHttpHarness.progressMessage)
        return IosCommandOutput.buildResult(output: "ran \(argv.joined(separator: " "))\n", exitCode: state.currentExitCode(), durationMs: 1200)
    }
}

struct PhoneHttpTestViewer: ReceptorFileViewer {
    let state: PhoneHttpTestState

    func view(input: ViewInput, arguments: [String: JsonValue], context: ToolContext) async throws -> ToolResult {
        state.addViewedPath(input.path)
        return ToolResult.text("viewed \(input.path)", isError: state.currentExitCode() != .ok)
    }
}

struct PhoneHttpHarness {
    static let base = "https://phone.example"
    static let redirect = "https://claude.ai/api/mcp/auth_callback"
    static let verifier = String(repeating: "v", count: 50)
    static let progressMessage = "Working"

    let state = PhoneHttpTestState()
    let sessions = AgentSessions(instanceId: "instance")
    let auth: AuthServer
    let router: PhoneHttpRouter

    static let noMetadata = ClientMetadataFetch(
        resolve: { _ in nil },
        download: { _, _ in nil },
        recordFailure: { _ in }
    )

    init(
        isBlocked: @escaping @Sendable () async -> Bool = { false },
        health: [String: JsonValue] = ["connections": .array([])],
        metadata: ClientMetadataFetch = noMetadata,
        isPairingOpen: Bool = true,
        pollWaitMs: Int64 = 0
    ) {
        let state = self.state
        let window = PairingWindow(clock: PhoneHttpTestClock(state: state))
        if isPairingOpen {
            window.hold()
        }
        auth = AuthServer(
            store: InMemoryOAuthStore(),
            clock: PhoneHttpTestClock(state: state),
            onPending: { state.addPending($0) },
            gate: { state.currentGate() },
            log: { action, detail, outcome in state.addAuditLine("\(action.key) \(outcome) \(detail)") },
            ids: SystemIds.shared,
            recordInputFailure: { state.addFailure($0) },
            pairing: window,
            pollWaitMs: pollWaitMs
        )
        let host = ReceptorOnlyToolHost(
            commandRunner: PhoneHttpTestRunner(state: state),
            fileViewer: PhoneHttpTestViewer(state: state),
            readMarks: ReadMarks(sessions: sessions, clock: PhoneHttpTestClock(state: state))
        )
        let mcp = McpServer(
            host: host,
            serverName: "Receptor",
            serverVersion: "test",
            instructions: "Use exec.",
            recordInputFailure: { state.addFailure($0) }
        )
        router = PhoneHttpRouter(
            isBlocked: isBlocked,
            mcp: mcp,
            authority: auth,
            readHealth: { health },
            metadata: metadata,
            recordInputFailure: { state.addFailure($0) },
            recordFailure: { state.addFailure($0) }
        )
    }

    func send(
        _ method: String,
        _ target: String,
        headers: [String: String] = [:],
        body: String = ""
    ) async throws -> PhoneHttpResponse {
        let request = try PhoneHttpRequest.parse(
            method: method,
            target: target,
            headers: headers,
            body: Data(body.utf8),
            source: .ofPeer("127.0.0.1")
        )
        return await router.handle(request, base: Self.base)
    }

    func sendMcp(token: String, _ message: [String: JsonValue]) async throws -> PhoneHttpResponse {
        let body = String(decoding: try JsonValue.object(message).toJsonData(), as: UTF8.self)
        return try await send(
            "POST",
            "/mcp",
            headers: ["Authorization": "Bearer \(token)", "Content-Type": "application/json"],
            body: body
        )
    }

    static func buildForm(_ fields: [(String, String)]) -> String {
        fields.map { "\(AuthServer.formUrlEncode($0.0))=\(AuthServer.formUrlEncode($0.1))" }.joined(separator: "&")
    }

    static func buildBasic(clientId: String, secret: String) -> String {
        "Basic " + Data("\(clientId):\(secret)".utf8).base64EncodedString()
    }

    static func parseLocationQuery(_ location: String) -> [String: String] {
        guard let start = location.firstIndex(of: "?") else {
            return [:]
        }
        return GatewayInput.parseQuery(String(location[location.index(after: start)...])) ?? [:]
    }
}
