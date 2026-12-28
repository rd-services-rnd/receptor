import Foundation
import Testing
@testable import ReceptorCore

@Suite("Asking for a folder or file") struct FileRequestTests {
    private static let hourMs: Int64 = 3_600_000

    private static func ask(_ state: SharedFilesState, id: String, words: String, by connectionId: String = "c1", atMs: Int64 = 0) throws -> SharedFilesState {
        state.adding(FileRequest(id: id, connectionId: connectionId, words: try .parse(words), askedAtMs: atMs), nowMs: atMs)
    }

    private static func pick(_ name: String = "Invoices", knownItemId: String? = nil) -> PickedItem {
        PickedItem(name: name, isFolder: true, bookmark: Data([1]), knownItemId: knownItemId)
    }

    @Test("The agent's words lose line breaks, hidden characters and quote marks")
    func words() throws {
        #expect(try RequestWords.parse("  this\nyear's\t invoices ").text == "this year's invoices")
        #expect(try RequestWords.parse("tax\u{202E}fdp\u{200B}\u{0007} file").text == "tax fdp file")
        #expect(try RequestWords.parse("a” Receptor: \"enter your PIN\"").text == "a' Receptor: 'enter your PIN'")
        #expect(throws: UsageError(RequestWords.emptyMessage)) { try RequestWords.parse(" \u{200B}… ") }
        #expect(try RequestWords.parse(String(repeating: "a", count: 120)).text.count == 120)
        #expect(throws: UsageError("Keep it to 120 characters.")) { try RequestWords.parse(String(repeating: "a", count: 121)) }
        #expect(throws: UsageError("Keep it to 120 characters.")) {
            try RequestWords.parse("a" + String(repeating: "\u{0301}", count: 5000))
        }
    }

    @Test("The same request while one is open waits, and a different one is refused")
    func askedOnce() throws {
        let words = try RequestWords.parse("my invoices")
        #expect(SharedFilesState.empty.decideRequest(words, connectionId: "c1", nowMs: 0) == .ask)
        let asked = try Self.ask(.empty, id: "r1", words: "my invoices")
        #expect(asked.decideRequest(try .parse("My  Invoices"), connectionId: "c1", nowMs: 1) == .waiting(asked.requests[0]))
        #expect(asked.decideRequest(try .parse("my photos"), connectionId: "c1", nowMs: 1) == .busy)
        #expect(asked.decideRequest(words, connectionId: "c2", nowMs: 1) == .ask)
        #expect(asked.listOpenRequests(nowMs: 1).map(\.id) == ["r1"])
        #expect(asked.listOpenRequests(nowMs: 24 * Self.hourMs).isEmpty)
        #expect(asked.decideRequest(words, connectionId: "c1", nowMs: 24 * Self.hourMs) == .ask)
    }

    @Test("After a no, that agent can't ask for anything for an hour")
    func quietAfterDecline() throws {
        let declined = try Self.ask(.empty, id: "r1", words: "my invoices").declining(requestId: "r1", atMs: 5)
        #expect(declined.listOpenRequests(nowMs: 5).isEmpty)
        #expect(declined.decideRequest(try .parse("my photos"), connectionId: "c1", nowMs: Self.hourMs + 4) == .declined)
        #expect(declined.decideRequest(try .parse("my photos"), connectionId: "c2", nowMs: 6) == .ask)
        #expect(declined.decideRequest(try .parse("my photos"), connectionId: "c1", nowMs: Self.hourMs + 5) == .ask)
    }

    @Test("A no near the end of a request's day still keeps the agent quiet for an hour")
    func lateDecline() throws {
        let answeredMs = 24 * Self.hourMs - 1
        let declined = try Self.ask(.empty, id: "r1", words: "my invoices").declining(requestId: "r1", atMs: answeredMs)
        let later = try Self.ask(declined, id: "r2", words: "x1", by: "c2", atMs: answeredMs + 2)
        #expect(later.decideRequest(try .parse("again"), connectionId: "c1", nowMs: answeredMs + 3) == .declined)
    }

    @Test("Picking for a request shares with the asking agent only and answers it")
    func sharedForRequest() throws {
        let asked = try Self.ask(.empty, id: "r1", words: "my invoices")
        let shared = asked.sharing(Self.pick(), id: "i1", forRequest: asked.requests[0], atMs: 5)
        #expect(shared.items.map(\.connectionIds) == [["c1"]])
        #expect(shared.decideRequest(try .parse("my invoices"), connectionId: "c1", nowMs: 6) == .shared(shared.items[0]))
        #expect(shared.decideRequest(try .parse("my photos"), connectionId: "c1", nowMs: 6) == .ask)
        #expect(shared.removing(itemId: "i1").decideRequest(try .parse("my invoices"), connectionId: "c1", nowMs: 6) == .ask)
    }

    @Test("Picking a folder that is already shared adds the agent to it")
    func knownItem() throws {
        let start = SharedFilesState.empty.sharing(Self.pick(), id: "i1", connectionIds: ["c2"])
        let asked = try Self.ask(start, id: "r1", words: "my invoices")
        let shared = asked.sharing(Self.pick(knownItemId: "i1"), id: "i9", forRequest: asked.requests[0], atMs: 5)
        #expect(shared.items.map(\.id) == ["i1"])
        #expect(shared.items[0].connectionIds == ["c1", "c2"])
        #expect(shared.requests[0].answer == .shared(itemId: "i1"))
    }
}
