import Foundation
import Testing
@testable import ReceptorCore

@Suite("Shared folders and files") struct SharedFilesStateTests {
    private static func share(_ state: SharedFilesState, _ name: String, id: String, with connectionIds: [String] = []) -> SharedFilesState {
        state.sharing(
            PickedItem(name: name, isFolder: !name.contains("."), bookmark: Data([1]), knownItemId: nil),
            id: id,
            connectionIds: connectionIds
        )
    }

    @Test("An agent sees only the items shared with it")
    func perAgent() {
        let state = Self.share(Self.share(.empty, "Invoices", id: "i1", with: ["c1"]), "Taxes", id: "i2")
        #expect(state.listItems(connectionId: "c1").map(\.agentPath) == ["shared/Invoices"])
        #expect(state.listItems(connectionId: "c2").isEmpty)
        #expect(state.findItem(named: "Taxes", connectionId: "c1") == nil)
        #expect(state.findItem(named: "Invoices", connectionId: "c1")?.id == "i1")
    }

    @Test("Turning an agent on or off changes that agent alone")
    func toggling() {
        let start = Self.share(.empty, "Invoices", id: "i1", with: ["c1"])
        let both = start.setting(itemId: "i1", connectionId: "c2", isShared: true)
        #expect(both.items[0].connectionIds == ["c1", "c2"])
        #expect(both.setting(itemId: "i1", connectionId: "c2", isShared: true) == both)
        #expect(both.setting(itemId: "i1", connectionId: "c1", isShared: false).items[0].connectionIds == ["c2"])
        #expect(both.setting(itemId: "gone", connectionId: "c1", isShared: false) == both)
    }

    @Test("Choosing at sign-in replaces what the agent had and leaves other agents alone")
    func choosing() {
        let first = Self.share(.empty, "Invoices", id: "i1", with: ["c1", "c2"])
        let state = Self.share(first, "Taxes", id: "i2")
        let chosen = state.choosing(itemIds: ["i2", "gone"], connectionId: "c1")
        #expect(chosen.listItems(connectionId: "c1").map(\.id) == ["i2"])
        #expect(chosen.listItems(connectionId: "c2").map(\.id) == ["i1"])
        #expect(chosen.choosing(itemIds: [], connectionId: "c1").listItems(connectionId: "c1").isEmpty)
    }

    @Test("Disconnecting an agent takes it off every item and drops its requests")
    func disconnect() throws {
        let request = FileRequest(id: "r1", connectionId: "c1", words: try .parse("my invoices"), askedAtMs: 0)
        let state = Self.share(.empty, "Invoices", id: "i1", with: ["c1", "c2"]).adding(request, nowMs: 0)
        let after = state.removing(connectionId: "c1")
        #expect(after.items[0].connectionIds == ["c2"])
        #expect(after.requests.isEmpty)
    }

    @Test("Names are safe path parts and never clash")
    func names() {
        #expect(SharedItem.buildName("Tax/2026\n", taken: []) == "Tax 2026")
        #expect(["", "  ", ".", ".."].map { SharedItem.buildName($0, taken: []) } == Array(repeating: "Shared", count: 4))
        #expect(SharedItem.buildName("invoices", taken: ["Invoices"]) == "invoices 2")
        #expect(SharedItem.buildName("a.pdf", taken: ["a.pdf", "a 2.pdf"]) == "a 3.pdf")
    }

    @Test("Renewing a bookmark keeps the name and the agents")
    func renewing() {
        let state = Self.share(.empty, "Invoices", id: "i1", with: ["c1"]).renewing(itemId: "i1", bookmark: Data([2]))
        #expect(state.items == [SharedItem(id: "i1", name: "Invoices", isFolder: true, bookmark: Data([2]), connectionIds: ["c1"])])
    }

    @Test("The stored file keeps its shape")
    func storedFile() throws {
        let request = FileRequest(id: "r1", connectionId: "c1", words: try .parse("my invoices"), askedAtMs: 0)
        let asked = SharedFilesState.empty.adding(request, nowMs: 0)
        let state = asked.sharing(
            PickedItem(name: "Invoices", isFolder: true, bookmark: Data([1]), knownItemId: nil),
            id: "i1", forRequest: request, atMs: 5
        )
        let stored = """
        {"content":{"items":[{"bookmark":"AQ==","connectionIds":["c1"],"id":"i1","isFolder":true,"name":"Invoices"}],\
        "requests":[{"answer":{"shared":{"itemId":"i1"}},"answeredAtMs":5,"connectionId":"c1","expiresAtMs":86400000,"id":"r1",\
        "words":{"text":"my invoices"}}]},"version":1}
        """
        #expect(String(decoding: try VersionedFile.build(state), as: UTF8.self) == stored)
        #expect(try VersionedFile.parse(Data(stored.utf8), as: SharedFilesState.self) == state)
    }

    @Test("A bookmark is used, renewed when stale, and missing when moved to the bin, deleted or out of reach")
    func bookmarks() {
        func decide(isStale: Bool = false, hasAccess: Bool = true, exists: Bool = true, path: [String] = ["Docs", "Invoices"]) -> BookmarkDecision {
            .decide(BookmarkFacts(isStale: isStale, hasAccess: hasAccess, exists: exists, pathComponents: path))
        }
        #expect(decide() == .use)
        #expect(decide(isStale: true) == .renew)
        #expect(decide(hasAccess: false) == .missing)
        #expect(decide(exists: false) == .missing)
        #expect(decide(isStale: true, path: ["Docs", ".Trash", "Invoices"]) == .missing)
        #expect(BookmarkDecision.decide(nil) == .missing)
    }

    @Test("An iCloud placeholder shows the real file name")
    func placeholders() {
        #expect(CloudPlaceholder.findRealName(".a.pdf.icloud") == "a.pdf")
        #expect(CloudPlaceholder.buildName("a.pdf") == ".a.pdf.icloud")
        for name in ["a.pdf", ".icloud", "a.icloud", ".hidden"] {
            #expect(CloudPlaceholder.findRealName(name) == nil)
        }
    }

    @Test("Every refusal about reach names the command that asks for a folder or file")
    func reachText() {
        #expect(FileReachText.buildOutOfReach("x/y").hint
            == "It reaches files under files/, shared/ and out/. To ask for a folder or file, run receptor files request \"<what you need>\".")
        #expect(FileReachText.buildMissing("shared/x").hint?.contains(FileReachText.requestCommand) == true)
        #expect(FileReachText.requestCommand.contains(IosCommand.filesRequest.name))
    }

    @Test("A refusal never starts with the path, and the agent reads the path in the case it was given", arguments: [
        (FileReachText.buildOutOfReach("shared/invoices/March.txt"), "not-found: Receptor can't reach shared/invoices/March.txt."),
        (FileReachText.buildMissing("shared/invoices/March.txt"), "not-found: Receptor can't find shared/invoices/March.txt on the phone."),
        (FileReachText.buildFolder("shared/invoices"), "failed: Receptor can't open shared/invoices, because it's a folder."),
        (
            FileReachText.buildDownloading("shared/invoices/March.txt", percent: 40),
            "unavailable: Receptor is still downloading shared/invoices/March.txt from iCloud (40%)."
        ),
        (
            FileReachText.buildDownloading("shared/invoices/March.txt"),
            "unavailable: Receptor is still downloading shared/invoices/March.txt from iCloud."
        ),
        (FileReachText.buildSlow("shared/invoices/March.txt"), "unavailable: Receptor couldn't open shared/invoices/March.txt in time."),
    ])
    func pathCase(failure: CommandFailure, line: String) {
        #expect(ToolRefusalText.build(failure).split(separator: "\n").first.map(String.init) == "receptor: " + line)
    }
}
