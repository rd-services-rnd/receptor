import CryptoKit
import XCTest

struct SavedAgent: Sendable {
    private struct NoStoredFolder: Error {}

    static let readCommand = "receptor files list"

    private static let id = "0123456789abcdef0123456789abcdef"
    private static let token = "ui-test-token"
    private static let mcpAddress = "http://127.0.0.1:8765/mcp"
    private static let returnAddress = "https://assistant.example/callback"
    private static let appGroup = "group.app.receptor.ios"
    private static let dayMs = 86_400_000

    private let folder: URL
    private let replacedFolder: URL

    @MainActor
    static func launch(_ test: XCTestCase) throws -> (ScreenTour, SavedAgent) {
        let first = ScreenTour.launch(test)
        first.app.terminate()
        let agent = try save()
        test.addTeardownBlock { @MainActor in
            first.app.terminate()
            try agent.putBackReplacedFolder()
        }
        let tour = ScreenTour.launch(test)
        tour.requireShown(ScreenIds.home)
        return (tour, agent)
    }

    @MainActor
    static func launchWithNotices(_ test: XCTestCase) throws -> (ScreenTour, SavedAgent) {
        let (tour, agent) = try launch(test)
        if tour.element(ScreenIds.homeOfferNotices).waitForExistence(timeout: ScreenTour.timeoutSeconds) {
            tour.tap(ScreenIds.homeOfferNotices)
            let allow = ScreenTour.springboard.buttons["Allow"]
            XCTAssertTrue(allow.waitForExistence(timeout: ScreenTour.timeoutSeconds), "iOS didn't ask about notifications")
            allow.tap()
        }
        return (tour, agent)
    }

    private static func save() throws -> SavedAgent {
        let folder = try findStoredFolder()
        let replacedFolder = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        try FileManager.default.moveItem(at: folder, to: replacedFolder)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let nowMs = Int(Date().timeIntervalSince1970 * 1000)
        try write(buildSignIns(nowMs: nowMs), to: folder.appending(path: "oauth.json"))
        try write(buildAnswer(nowMs: nowMs), to: folder.appending(path: "audit.jsonl"))
        try write(buildOwner(), to: folder.appending(path: "owner.json"))
        try Data("allow".utf8).write(to: folder.appending(path: "ai-sharing.txt"))
        return SavedAgent(folder: folder, replacedFolder: replacedFolder)
    }

    func putBackReplacedFolder() throws {
        try FileManager.default.removeItem(at: folder)
        try FileManager.default.moveItem(at: replacedFolder, to: folder)
    }

    func run(_ command: String) async throws -> String {
        guard let url = URL(string: Self.mcpAddress) else {
            throw URLError(.badURL)
        }
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json, text/event-stream", forHTTPHeaderField: "Accept")
        request.setValue("Bearer \(Self.token)", forHTTPHeaderField: "Authorization")
        request.setValue("2025-06-18", forHTTPHeaderField: "MCP-Protocol-Version")
        request.httpBody = try JSONSerialization.data(withJSONObject: [
            "jsonrpc": "2.0", "id": 1, "method": "tools/call",
            "params": ["name": "exec", "arguments": ["cmd": command]],
        ])
        return String(decoding: try await URLSession.shared.data(for: request).0, as: UTF8.self)
    }

    private static func findStoredFolder() throws -> URL {
        let containers = URL.homeDirectory
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appending(path: "Shared/AppGroup", directoryHint: .isDirectory)
        for container in try FileManager.default.contentsOfDirectory(at: containers, includingPropertiesForKeys: nil) {
            let details = container.appending(path: ".com.apple.mobile_container_manager.metadata.plist")
            let owner = NSDictionary(contentsOf: details)?["MCMMetadataIdentifier"] as? String
            if owner == appGroup {
                return container.appending(path: "Receptor", directoryHint: .isDirectory)
            }
        }
        throw NoStoredFolder()
    }

    private static func write(_ object: [String: Any], to url: URL) throws {
        try JSONSerialization.data(withJSONObject: object).write(to: url)
    }

    private static func buildSignIns(nowMs: Int) -> [String: Any] {
        let tokenHash = hash(Data(token.utf8))
        let client: [String: Any] = [
            "clientId": "client", "clientName": "Claude", "redirectUris": [returnAddress],
            "createdAt": nowMs, "metadataDocument": false, "registration": "FINISHED",
        ]
        let connection: [String: Any] = [
            "id": id, "clientId": "client", "clientName": "Claude", "redirectUri": returnAddress, "grant": "grant",
            "createdAt": nowMs, "lastUsedAt": nowMs, "signedInAt": nowMs, "name": "Claude", "via": "",
            "path": ["type": "receptor.core.auth.SignInPath.Unknown"],
        ]
        let access: [String: Any] = [
            "tokenHash": tokenHash, "kind": "ACCESS", "connectionId": id, "resource": mcpAddress, "expiresAt": nowMs + dayMs,
        ]
        return [
            "clients": [client], "connections": [connection],
            "codesByHash": [String: Any](), "tokensByHash": [tokenHash: access],
        ]
    }

    private static func buildAnswer(nowMs: Int) throws -> [String: Any] {
        let (action, outcome, first) = ("cmd", "ok", String(repeating: "0", count: 64))
        let hashed = try JSONEncoder().encode(["1", String(nowMs), id, action, readCommand, outcome, first])
        return [
            "seq": 1, "ts": nowMs, "actor": id, "action": action, "detail": readCommand, "outcome": outcome,
            "prev": first, "hash": hash(hashed),
        ]
    }

    private static func hash(_ data: Data) -> String {
        SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
    }

    private static func buildOwner() -> [String: Any] {
        let on = ["on": [String: Any]()]
        let settings: [String: Any] = [
            "asking": ["webhooks", "answers", "texts", "shares", "calls"], "asksAfterReading": true, "asksEveryStep": true,
            "canAct": true, "canUseAnyApp": false, "code": "none", "internet": "off", "messagingApps": "always",
            "usesRiskyAbilities": false,
        ]
        let agent: [String: Any] = [
            "abilities": ["files"], "canAskToChange": false, "pause": on,
            "record": ["choice": "ask_me_first", "settings": settings],
        ]
        let state: [String: Any] = [
            "hasFinishedWelcome": true, "pause": on, "deviceAbilities": ["files"], "agents": [id: agent],
        ]
        return ["version": 5, "state": state]
    }
}
