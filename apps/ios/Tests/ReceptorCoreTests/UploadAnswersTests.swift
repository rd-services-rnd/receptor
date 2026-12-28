import Foundation
import Testing
@testable import ReceptorCore

@Suite("Uploads through a link") struct UploadAnswersTests {
    private struct DiskFull: Error {}

    private final class Meeting: @unchecked Sendable {
        private struct NobodyCame: Error {}

        private static let longestWaitSeconds: TimeInterval = 20
        private let condition = NSCondition()
        private var missing: Int

        init(count: Int) {
            missing = count
        }

        func wait() throws {
            let deadline = Date(timeIntervalSinceNow: Self.longestWaitSeconds)
            try condition.withLock {
                missing -= 1
                condition.broadcast()
                while missing > 0 {
                    guard condition.wait(until: deadline) else { throw NobodyCame() }
                }
            }
        }
    }

    private let fixture = FileLinkFixture()

    private func send(
        _ method: String,
        _ token: String,
        name: String? = nil,
        query: [String: String] = [:],
        contentType: String? = nil,
        body: Data = Data(),
        onSave: @escaping @Sendable () throws -> Void = {}
    ) async throws -> GatewayTestReply {
        let fixture = self.fixture
        let uploads = UploadAnswers(links: fixture.links, clock: fixture.clock, ports: UploadPorts(
            canReceive: { fixture.owner.find().canReceiveUpload($0) },
            save: { files, link in
                try onSave()
                return files.map { file in
                    fixture.log.append("save \(link.folder)/\(file.name.value) \(String(decoding: file.bytes, as: UTF8.self))")
                    return SavedUpload(name: file.name.value, path: "\(link.folder)/\(file.name.value)")
                }
            },
            discard: { saved, _ in fixture.log.append("discard \(saved.map(\.path))") },
            recordUpload: { saved, link in fixture.log.append("record \(link.connectionId) \(saved.name)") }
        ))
        return try await PhoneHttpHarness.sendThroughGateway(
            PhoneHttpHarness().buildGatewayHandler(uploads: uploads),
            method: method,
            path: "/u/\(token)" + (name.map { "/\($0)" } ?? ""),
            query: query,
            headers: contentType.map { ["content-type": $0] } ?? [:],
            bytes: body
        )
    }

    @Test("A sent file lands in the link's folder, is recorded, and uses the link up", arguments: ["PUT", "POST"])
    func wholeFile(method: String) async throws {
        let link = try fixture.createUpload()
        let sent = try await send(method, link.token, name: "a%20b.txt", body: Data("hello".utf8))
        #expect(sent.status == 200)
        #expect(sent.body == "ok a b.txt\n")
        #expect(fixture.log.list() == ["save out/inbox/a b.txt hello", "record c1 a b.txt"])
        let again = try await send(method, link.token, body: Data("hello".utf8))
        #expect(again.status == 404)
        #expect(again.body == "This upload link has expired or has been used.\n")
        #expect(fixture.store.find() == .empty)
    }

    @Test("The name can come in the address, and a file without one gets a name")
    func names() async throws {
        #expect(try await send("PUT", try fixture.createUpload().token, query: ["name": "../q.txt"]).body == "ok q.txt\n")
        #expect(try await send("PUT", try fixture.createUpload().token).body == "ok upload-1000000\n")
    }

    @Test("A browser form can hold several files")
    func form() async throws {
        let parts = ["a.txt", "b.txt"].map {
            "--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"\($0)\"\r\n\r\n\($0)\r\n"
        }
        let sent = try await send(
            "POST", try fixture.createUpload().token, contentType: "multipart/form-data; boundary=b", body: Data((parts.joined() + "--b--").utf8)
        )
        #expect(sent.body == "ok a.txt b.txt\n")
        #expect(fixture.log.list() == [
            "save out/inbox/a.txt a.txt", "save out/inbox/b.txt b.txt", "record c1 a.txt", "record c1 b.txt",
        ])
    }

    @Test("A file in a form keeps a line that starts like the form's boundary", arguments: ["--bc", "--b--c", "--b--  "])
    func lookalikeLine(line: String) async throws {
        let text = "one\r\n\(line)\r\ntwo"
        let sent = try await send(
            "POST",
            try fixture.createUpload().token,
            contentType: "multipart/form-data; boundary=b",
            body: Data("--b\r\nContent-Disposition: form-data; filename=\"a.txt\"\r\n\r\n\(text)\r\n--b--\r\n".utf8)
        )
        #expect(sent.status == 200)
        #expect(fixture.log.list() == ["save out/inbox/a.txt \(text)", "record c1 a.txt"])
    }

    @Test("Opening the page keeps the link")
    func page() async throws {
        let link = try fixture.createUpload()
        #expect(try await send("GET", link.token).status == 200)
        #expect(fixture.links.findUploadable(token: link.token) == link)
        #expect(try await send("GET", "unknown").status == 404)
    }

    @Test("A form with no file, too many files or too much is refused and keeps the link")
    func refused() async throws {
        let link = try fixture.createUpload()
        let form = "multipart/form-data; boundary=b"
        #expect(try await send("POST", link.token, contentType: form, body: Data("--b--".utf8)).body == "No file in the request.\n")
        #expect(try await send("POST", link.token, contentType: form, body: Data("junk".utf8)).status == 400)
        let part = "--b\r\nContent-Disposition: form-data; filename=\"a\"\r\n\r\n\r\n"
        let many = String(repeating: part, count: UploadAnswers.maxFiles + 1) + "--b--"
        #expect(try await send("POST", link.token, contentType: form, body: Data(many.utf8)).body == "An upload can hold up to 100 files.\n")
        let tooBig = try await send("PUT", link.token, body: Data(count: 1_000_001))
        #expect(tooBig.status == 413)
        #expect(tooBig.body == "The upload is larger than 1 MB.\n")
        #expect(fixture.log.list().isEmpty)
        #expect(try await send("PUT", link.token, body: Data(count: 1_000_000)).status == 200)
    }

    @Test("A file that can't be saved keeps the link")
    func notSaved() async throws {
        let link = try fixture.createUpload()
        await #expect(throws: DiskFull.self) { try await send("PUT", link.token, onSave: { throw DiskFull() }) }
        #expect(fixture.links.findUploadable(token: link.token) == link)
    }

    @Test("A file is thrown away when the agent is paused or its link ends while it is saved", arguments: [true, false])
    func endedWhileSaving(isPaused: Bool) async throws {
        let link = try fixture.createUpload()
        let fixture = self.fixture
        let sent = try await send("PUT", link.token, name: "a.txt", body: Data("hello".utf8), onSave: {
            if isPaused { fixture.owner.pauseAgent() } else { fixture.links.endAll(connectionId: "c1") }
        })
        #expect(sent.status == 404)
        #expect(fixture.log.list() == ["save out/inbox/a.txt hello", "discard [\"out/inbox/a.txt\"]"])
    }

    @Test("Two uploads at once can't both use the link")
    func onlyOnce() async throws {
        let link = try fixture.createUpload()
        let bothSaved = Meeting(count: 2)
        async let first = send("PUT", link.token, name: "a.txt", body: Data("one".utf8), onSave: { try bothSaved.wait() })
        async let second = send("PUT", link.token, name: "b.txt", body: Data("two".utf8), onSave: { try bothSaved.wait() })
        let replies = try await [(name: "a.txt", reply: first), (name: "b.txt", reply: second)]

        let winner = try #require(replies.first { $0.reply.status == 200 })
        let loser = try #require(replies.first { $0.reply.status == 404 })
        #expect(winner.reply.body == "ok \(winner.name)\n")
        #expect(loser.reply.body == UploadAnswers.goneText)
        let log = fixture.log.list()
        #expect(Set(log.filter { $0.hasPrefix("save") }) == ["save out/inbox/a.txt one", "save out/inbox/b.txt two"])
        #expect(log.filter { $0.hasPrefix("discard") } == ["discard [\"out/inbox/\(loser.name)\"]"])
        #expect(log.filter { $0.hasPrefix("record") } == ["record c1 \(winner.name)"])
        #expect(log.count == 4)
        #expect(fixture.store.find() == .empty)
    }

    @Test("A paused agent, or one without Files, receives nothing")
    func notShared() async throws {
        let link = try fixture.createUpload()
        fixture.owner.pauseAgent()
        #expect(try await send("GET", link.token).status == 404)
        #expect(try await send("PUT", link.token).status == 404)
        fixture.owner.pauseAgent(false)
        let state = fixture.owner.find()
        fixture.owner.save(OwnerState(hasFinishedWelcome: true, pause: .on, deviceAbilities: [], agents: state.agents))
        #expect(try await send("PUT", link.token).status == 404)
        #expect(fixture.log.list().isEmpty)
    }

    @Test("An upload link expires, survives a restart until then, and ends with its agent's other links")
    func lifetime() throws {
        let link = try fixture.createUpload()
        let other = try fixture.createUpload(connectionId: "c2")
        _ = try fixture.create()
        #expect(fixture.restart().findUploadable(token: link.token) == link)
        #expect(fixture.links.listLiveUploads(connectionId: "c1") == [link])
        #expect(fixture.links.findDownloadable(token: link.token) == nil)
        #expect(try fixture.links.revoke(.id(prefix: other.id), connectionId: "c1", by: .agent) == 0)
        #expect(try fixture.links.revoke(.all, connectionId: "c1", by: .agent) == 2)
        #expect(fixture.store.find() == FileLinksFile(links: [], uploads: [other]))
        fixture.clock.advance(ms: 1000)
        #expect(fixture.links.findUploadable(token: other.token) == nil)
        #expect(!fixture.links.claimUpload(other))
    }

    @Test("Pausing an agent that has only an upload link ends it for good and is recorded")
    func pause() throws {
        let link = try fixture.createUpload()
        let audit = AuditLog(store: InMemoryAuditStore(), clock: fixture.clock)
        fixture.owner.pauseAgent()
        AgentFileLinks(links: fixture.links, audit: audit, findAgentName: { _ in "Claude" }).endAndRecordForPausedAgents(in: fixture.owner.find())
        fixture.owner.pauseAgent(false)
        #expect(fixture.links.findUploadable(token: link.token) == nil)
        #expect(audit.recent(limit: 5).map(\.action) == ["files.ended"])
        fixture.owner.pauseAgent()
        #expect(throws: (any Error).self) { try fixture.createUpload() }
    }

    @Test("The address of a link holds the route and the token, and nothing about the folder")
    func address() throws {
        let route = try #require(GatewayRoute.find("0123456789ab.\(String(repeating: "0", count: 32))."))
        let link = try fixture.createUpload()
        #expect(link.buildUrl(FileLinkAddress(origin: "https://mcp.example", route: route)) == "https://mcp.example/u/\(route.prefix)\(link.token)")
    }
}
