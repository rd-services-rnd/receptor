import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

private struct NoChanges: ChangeProviding {
    func prepare(_ call: IosCommandCall, caller: CommandCaller) async throws -> PreparedChange<CommandOutcome> {
        throw Reasons.fail(.unavailable, "This test changes nothing.")
    }
}

struct FilesShareProviderTests {
    private func readAll(_ file: OpenedFile) async throws -> String {
        var data = Data()
        for try await chunk in file.chunks {
            data.append(chunk)
        }
        return String(decoding: data, as: UTF8.self)
    }

    @Test func aSharedFileGetsALinkThatServesItsBytes() async throws {
        let sharing = try FileSendFixture()
        defer { sharing.fixture.delete() }
        try sharing.fixture.write("hello", at: "picked/Invoices/a.txt")
        try sharing.fixture.share("picked/Invoices")

        let outcome = try await CapabilityFixture.run(sharing.share, "files share shared/Invoices/a.txt --once --json")
        let link = try #require(sharing.links.listLive(connectionId: "c1").first)
        let opened = try #require(sharing.files.open(link))

        let record = try #require(JSONSerialization.jsonObject(with: Data(outcome.output.utf8)) as? [String: Any])
        #expect(Set(record.keys) == ["url", "path", "expires", "once"])
        #expect(record["path"] as? String == "shared/Invoices/a.txt")
        #expect(record["once"] as? Bool == true)
        #expect(link.version.sizeBytes == 5)
        #expect(opened.version == link.version)
        #expect(try await readAll(opened) == "hello")
    }

    @Test func theOwnerIsShownWhatWillBeSentBeforeAnyLinkExists() async throws {
        let sharing = try FileSendFixture()
        defer { sharing.fixture.delete() }
        try sharing.fixture.write("hello", at: "files/a.txt")

        let prepared = await sharing.share.prepare(try CapabilityFixture.parse("files share files/a.txt"), caller: CapabilityFixture.caller)

        guard case .ready(.send(let send), _) = prepared else {
            Issue.record("The file was refused")
            return
        }
        #expect(send.place.name == "a.txt")
        #expect(send.sizeBytes == 5)
        #expect(!send.needsReceptorOpen)
        #expect(sharing.links.listLive().isEmpty)
    }

    @Test func anAgentPausedJustAfterTheOwnerSaidYesGetsNoLink() async throws {
        let sharing = try FileSendFixture(findRefusal: { _ in .agentPaused })
        defer { sharing.fixture.delete() }
        try sharing.fixture.write("hello", at: "files/a.txt")
        let prepared = await sharing.share.prepare(try CapabilityFixture.parse("files share files/a.txt"), caller: CapabilityFixture.caller)
        guard case .ready(_, let run) = prepared else {
            Issue.record("The file was refused")
            return
        }

        let outcome = await run()

        #expect(outcome.exitCode == RefusalReason.paused.exitCode)
        #expect(sharing.links.listLive().isEmpty)
    }

    @Test func aFolderIsRefusedAndMakesNoLink() async throws {
        let sharing = try FileSendFixture()
        defer { sharing.fixture.delete() }
        try sharing.fixture.write("hello", at: "picked/Invoices/a.txt")
        try sharing.fixture.share("picked/Invoices")

        let outcome = try await CapabilityFixture.run(sharing.share, "files share shared/Invoices")

        #expect(outcome.output.hasPrefix("receptor: failed: Receptor can't share shared/Invoices, because it's a folder."))
        #expect(sharing.links.listLive().isEmpty)
    }

    @Test func anotherAgentsFolderCannotBeSent() async throws {
        let sharing = try FileSendFixture()
        defer { sharing.fixture.delete() }
        try sharing.fixture.write("hello", at: "picked/Invoices/a.txt")
        try sharing.fixture.share("picked/Invoices")

        let outcome = try await CapabilityFixture.run(
            sharing.share, "files share shared/Invoices/a.txt", caller: SharedFilesFixture.otherCaller
        )

        #expect(outcome.output.hasPrefix("receptor: not-found: "))
        #expect(sharing.links.listLive().isEmpty)
    }

    @Test func aLinkStopsServingWhenTheFolderIsNoLongerShared() async throws {
        let sharing = try FileSendFixture()
        defer { sharing.fixture.delete() }
        try sharing.fixture.write("hello", at: "picked/Invoices/a.txt")
        try sharing.fixture.share("picked/Invoices")
        _ = try await CapabilityFixture.run(sharing.share, "files share shared/Invoices/a.txt")
        let link = try #require(sharing.links.listLive().first)

        _ = sharing.fixture.shared.store.change { state in
            (state.setting(itemId: "i1", connectionId: "c1", isShared: false), ())
        }

        #expect(sharing.files.open(link) == nil)
    }

    @Test func aFileThatChangesWhileItIsSentIsCutOff() async throws {
        let sharing = try FileSendFixture()
        defer { sharing.fixture.delete() }
        try sharing.fixture.write("hello", at: "files/a.txt")
        let opened = try FileChunks.open(sharing.fixture.getUrl("files/a.txt"), contentType: "text/plain", access: nil) { _ in }

        try sharing.fixture.write("hello, and more", at: "files/a.txt")

        await #expect(throws: GatewayReplyCutOff.self) { try await readAll(opened) }
    }

    @Test(arguments: [
        (PhotoOriginal.downloading(percent: 40), "receptor: unavailable: Receptor is still downloading photos/p1 from iCloud (40%)."),
        (.missing, "receptor: not-found: No photo with id p1."),
        (.failed, "receptor: failed: Photos couldn't give Receptor the original of p1."),
    ])
    func aPhotoThatIsNotReadySaysWhyAndMakesNoLink(photo: PhotoOriginal, refusal: String) async throws {
        let sharing = try FileSendFixture(photo: photo)
        defer { sharing.fixture.delete() }

        let outcome = try await CapabilityFixture.run(sharing.share, "files share photos/p1")

        #expect(outcome.output.hasPrefix(refusal))
        #expect(sharing.links.listLive().isEmpty)
    }

    @Test func eachAgentListsAndEndsOnlyItsOwnLinks() async throws {
        let sharing = try FileSendFixture()
        defer { sharing.fixture.delete() }
        try sharing.fixture.write("hello", at: "files/a.txt")
        _ = try await CapabilityFixture.run(sharing.share, "files share files/a.txt")
        let other = SharedFilesFixture.otherCaller

        let own = try await CapabilityFixture.run(sharing.list, "files links --fields kind,path,once")
        let theirs = try await CapabilityFixture.run(sharing.list, "files links", caller: other)
        let theirRevoke = try await CapabilityFixture.run(sharing.list, "files revoke all", caller: other)
        #expect(sharing.links.listLive().count == 1)
        let revoke = try await CapabilityFixture.run(sharing.list, "files revoke all")

        #expect(own == .ok("kind\tpath\tonce\nshare\tfiles/a.txt\tfalse\n"))
        #expect(theirs == .ok("(none)\n"))
        #expect(theirRevoke == .ok("revoked 0 links\n"))
        #expect(revoke == .ok("revoked 1 link\n"))
        #expect(sharing.links.listLive().isEmpty)
    }

    @Test @MainActor func sendingAsksTheOwnerWithTheFileNamedAndADeclineMakesNoLink() async throws {
        let sharing = try FileSendFixture()
        defer { sharing.fixture.delete() }
        try sharing.fixture.write("hello", at: "files/a.txt")
        let folder = sharing.fixture.temporary.folder
        let clock = FixedClock(nowValueMs: SharedFilesFixture.nowMs)
        let store = FileOwnerStore(folder: folder)
        #expect(store.save(OwnerFixture.buildState(mode: .trusted)))
        let model = OwnerModel(
            ownerStore: store,
            oauthStore: InMemoryOAuthStore(),
            audit: sharing.fixture.audit,
            biometric: CountingBiometric(),
            clock: clock,
            status: FileStatusPublisher(folder: folder)
        )
        let asker = RecordingAsker(answer: Reasons.fail(.declined, "no"))
        let runner = AppCommandRunner(
            ownerStore: store,
            audit: sharing.fixture.audit,
            references: sharing.references,
            clock: clock,
            providers: [sharing.share],
            changes: NoChanges(),
            model: model,
            asker: asker,
            readMarks: ReadMarks(sessions: AgentSessions(instanceId: "instance"), clock: clock),
            deviceNoun: "iPhone"
        )

        let result = try await runner.run(
            argv: ["files", "share", "files/a.txt"],
            stdin: nil,
            input: try ExecInput.parse(["cmd": .string("receptor files share files/a.txt")]),
            context: OwnerFixture.buildContext()
        )

        #expect(result.isError)
        #expect(asker.sends.map(\.place.name) == ["a.txt"])
        #expect(asker.sends.map(\.link.worksFor) == ["1 hour"])
        #expect(sharing.links.listLive().isEmpty)
    }
}
