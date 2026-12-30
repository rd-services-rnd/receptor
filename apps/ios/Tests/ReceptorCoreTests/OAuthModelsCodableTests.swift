import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

private final class MutableClock: Clock, @unchecked Sendable {
    private let lock = NSLock()
    private var currentMs: Int64

    init(_ initialMs: Int64) {
        self.currentMs = initialMs
    }

    func nowMs() -> Int64 {
        lock.withLock { currentMs }
    }

    func advance(by deltaMs: Int64) {
        lock.withLock { currentMs += deltaMs }
    }
}

@Suite struct OAuthModelsCodableTests {
    @Test func modelsPreserveExactFieldNamesAndRoundTrip() throws {
        let encoder = JSONEncoder()
        let decoder = JSONDecoder()

        let client = OAuthClient(
            clientId: "rc_1",
            clientName: "Claude",
            redirectUris: ["https://claude.ai/cb"],
            secretHash: "abc",
            createdAt: 1000,
            metadataDocument: true,
            registration: .unfinished
        )
        let clientJson = try encoder.encode(client)
        let clientMap = try JSONSerialization.jsonObject(with: clientJson) as? [String: Any]
        #expect(clientMap?["registration"] as? String == "UNFINISHED")
        #expect(clientMap?["metadataDocument"] as? Bool == true)
        #expect(try decoder.decode(OAuthClient.self, from: clientJson) == client)

        let paths: [SignInPath] = [.thisPhone, .receptorAddress, .tailnet(peer: "100.64.0.9"), .unknown]
        for path in paths {
            let connection = Connection(
                id: "c1",
                clientId: "rc_1",
                clientName: "Claude",
                redirectUri: "https://claude.ai/cb",
                grant: "rg_1",
                createdAt: 10,
                lastUsedAt: 20,
                signedInAt: 30,
                name: "Work",
                via: "This phone",
                path: path
            )
            let data = try encoder.encode(connection)
            let decoded = try decoder.decode(Connection.self, from: data)
            #expect(decoded == connection)
            #expect(decoded.principal(execMode: .receptor) == Principal(
                connectionId: "c1",
                clientId: "rc_1",
                clientName: "Work",
                grant: "rg_1",
                execMode: .receptor
            ))
        }

        let replay = RefreshReplay(successorAccessHash: "ah", successorRefreshHash: "rh", sealedReply: "sealed")
        let token = TokenRecord(
            tokenHash: "th",
            kind: .usedRefresh,
            connectionId: "c1",
            resource: "https://phone.example/mcp",
            expiresAt: 9999,
            replay: replay,
            rotatedFromHash: "prev"
        )
        let tokenData = try encoder.encode(token)
        let tokenMap = try JSONSerialization.jsonObject(with: tokenData) as? [String: Any]
        #expect(tokenMap?["kind"] as? String == "USED_REFRESH")
        #expect(try decoder.decode(TokenRecord.self, from: tokenData) == token)
    }

    @Test func anUnfinishedConnectionAndAClientWithoutASecretReadBack() throws {
        let connection = Connection(
            id: "c1",
            clientId: "client-1",
            clientName: "Agent",
            redirectUri: "http://127.0.0.1/cb",
            grant: "rg_1",
            createdAt: 0,
            lastUsedAt: 0
        )
        let connectionJson = """
            {"clientId":"client-1","clientName":"Agent","createdAt":0,"grant":"rg_1","id":"c1","lastUsedAt":0,"name":"Agent",\
            "path":{"type":"receptor.core.auth.SignInPath.Unknown"},"redirectUri":"http://127.0.0.1/cb","via":""}
            """
        #expect(try JSONDecoder().decode(Connection.self, from: Data(connectionJson.utf8)) == connection)

        let client = OAuthClient(clientId: "c1", clientName: "Claude", redirectUris: ["https://claude.ai/cb"], createdAt: 5)
        let clientJson = """
            {"clientId":"c1","clientName":"Claude","createdAt":5,"metadataDocument":false,\
            "redirectUris":["https://claude.ai/cb"],"registration":"FINISHED"}
            """
        #expect(try JSONDecoder().decode(OAuthClient.self, from: Data(clientJson.utf8)) == client)

        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys, .withoutEscapingSlashes]
        #expect(String(decoding: try encoder.encode(connection), as: UTF8.self) == connectionJson)
        #expect(String(decoding: try encoder.encode(client), as: UTF8.self) == clientJson)
    }

    @Test func clientNameCleansHiddenCharsAndTruncatesSafely() {
        #expect(ClientName.parse("Claude\u{202E}gpj.exe") == "Claudegpj.exe")
        #expect(ClientName.parse("\u{2066}Claude\u{2069}") == "Claude")
        #expect(ClientName.parse("Cl\u{0000}au\u{200B}de\u{0007}") == "Claude")
        #expect(ClientName.parse("Reconnect\nClaude?\u{2028} read\t\tand  act") == "Reconnect Claude? read and act")
        #expect(ClientName.parse("  " + String(repeating: "a", count: ClientName.limit + 5) + "  ") == String(repeating: "a", count: ClientName.limit))
        #expect(ClientName.parse("\u{202E}\u{200B} \n") == nil)
        #expect(ClientName.parse(nil) == nil)
        #expect(ClientName.parse("Claude Code — 日本語 Ñandú") == "Claude Code — 日本語 Ñandú")
    }

    @Test func matchNumberGeneratesThreeUniqueTwoDigitChoicesAndValidates() {
        final class SequenceSource: @unchecked Sendable {
            private let lock = NSLock()
            private let seq = [32, 32, 7, 50, 0, 0, 0]
            private var index = 0

            func next(bound: Int) -> Int {
                lock.withLock {
                    let value = seq[index % seq.count] % bound
                    index += 1
                    return value
                }
            }
        }
        let source = SequenceSource()
        let seqIds = Ids(
            fillBytes: { Data(count: $0) },
            nextInt: { source.next(bound: $0) }
        )
        let match = MatchNumber.build(ids: seqIds)
        #expect(Set(match.choices) == ["42", "17", "60"])
        #expect(match.answer == "42")
        #expect(match.isAnswer("42"))
        #expect(!match.isAnswer("17"))
        #expect(!match.isAnswer(""))

        #expect(MatchNumber.isShowable("42"))
        for bad in ["", "7", "07", "100", "4a", "<b>"] {
            #expect(!MatchNumber.isShowable(bad))
        }
    }

    @Test func pairingWindowTracksHoldersAndGracePeriod() {
        let clock = MutableClock(1_000_000)
        let window = PairingWindow(clock: clock)
        #expect(!window.isOpen())
        window.release()
        #expect(!window.isOpen())

        window.hold()
        #expect(window.isOpen())
        clock.advance(by: PairingWindow.graceMs * 10)
        #expect(window.isOpen())

        window.hold()
        window.release()
        clock.advance(by: PairingWindow.graceMs * 10)
        #expect(window.isOpen())

        window.release()
        clock.advance(by: PairingWindow.graceMs - 1)
        #expect(window.isOpen())
        clock.advance(by: 1)
        #expect(!window.isOpen())
    }

    @Test func unfinishedRegistrationsReplaceableAgentsAndAuditRateLimit() {
        let nowMs: Int64 = 10_000_000
        let old = OAuthClient(clientId: "old", clientName: "Old", redirectUris: ["https://a.example/cb"], createdAt: nowMs - UnfinishedRegistrations.ttlMs, registration: .unfinished)
        let kept = OAuthClient(clientId: "kept", clientName: "Kept", redirectUris: ["https://a.example/cb"], createdAt: nowMs - UnfinishedRegistrations.ttlMs, registration: .unfinished)
        let finished = OAuthClient(clientId: "fin", clientName: "Fin", redirectUris: ["https://a.example/cb"], createdAt: nowMs - UnfinishedRegistrations.ttlMs, registration: .finished)
        let deleted = UnfinishedRegistrations.listToDelete(clients: [old, kept, finished], inUseClientIds: ["kept"], nowMs: nowMs)
        #expect(deleted.map(\.clientId) == ["old"])

        let c1 = Connection(id: "c1", clientId: "cl1", clientName: "Claude Code", redirectUri: "https://a/cb", grant: "g1", createdAt: 100, lastUsedAt: 200, signedInAt: 150)
        let c2 = Connection(id: "c2", clientId: "cl2", clientName: "Claude Code (mac)", redirectUri: "https://a/cb", grant: "g2", createdAt: 300, lastUsedAt: 400)
        let c3 = Connection(id: "c3", clientId: "cl3", clientName: "ChatGPT", redirectUri: "https://a/cb", grant: "g3", createdAt: 500, lastUsedAt: 500)
        let list = ReplaceableAgents.list(clientName: "Claude Code", connections: [c1, c2, c3], isSignedIn: { _ in false })
        #expect(list.map(\.id) == ["c2", "c1"])

        let match = MatchNumber.build(ids: SystemIds.shared)
        #expect(SignInAnswer.decide(approved: true, signed: true, match: match, pickedNumber: match.answer) == .approved)
        #expect(SignInAnswer.decide(approved: true, signed: false, match: match, pickedNumber: match.answer) == .noValidFingerprint)
        #expect(SignInAnswer.decide(approved: false, signed: false, match: match, pickedNumber: match.answer) == .declined)
        #expect(SignInAnswer.decide(approved: true, signed: true, match: match, pickedNumber: nil) == .wrongNumber)

        let clock = MutableClock(1_000)
        let rateLimit = OAuthAuditRateLimit(maxPerWindow: 2, windowMs: 60_000, clock: clock)
        #expect(rateLimit.admit())
        #expect(rateLimit.admit())
        #expect(!rateLimit.admit())
        clock.advance(by: 60_000)
        #expect(rateLimit.admit())
    }

    @Test func anAgentIsUsedOnlyOnceItHasCalledATool() {
        func build(lastUsedAt: Int64) -> Connection {
            Connection(
                id: "c1", clientId: "cl1", clientName: "Claude", redirectUri: "https://a/cb", grant: "g1",
                createdAt: 100, lastUsedAt: lastUsedAt, signedInAt: 150
            )
        }
        #expect(build(lastUsedAt: 100).usedAt == nil)
        #expect(build(lastUsedAt: 200).usedAt == 200)
    }
}
