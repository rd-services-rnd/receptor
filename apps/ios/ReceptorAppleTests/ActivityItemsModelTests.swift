import Foundation
import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct ActivityItemsModelTests {
    private struct Shared {
        let sharing: FileSendFixture
        let model: ActivityItemsModel
        let biometric: CountingBiometric
        let seq: Int64

        @MainActor func getLink() throws -> ActivityLink {
            try #require(model.findEntry(seq: seq)?.link)
        }
    }

    private func share(answer: BiometricOutcome = .approved, isOnline: Bool = true) async throws -> Shared {
        let sharing = try FileSendFixture()
        let fixture = sharing.fixture
        try fixture.write("hello", at: "files/a.txt")
        let outcome = try await CapabilityFixture.run(sharing.share, "files share files/a.txt --once")
        let entry = fixture.audit.record(actor: "c1", action: OwnerAuditAction.cmd.key, detail: "receptor files share files/a.txt --once")
        sharing.references.add(try #require(outcome.subject), to: entry)
        let biometric = CountingBiometric(answer: answer)
        let clock = FixedClock(nowValueMs: SharedFilesFixture.nowMs)
        let owner = OwnerModel(
            ownerStore: FileOwnerStore(folder: fixture.temporary.folder),
            oauthStore: InMemoryOAuthStore(),
            audit: fixture.audit,
            biometric: biometric,
            clock: clock,
            status: FileStatusPublisher(folder: fixture.temporary.folder)
        )
        let route = try #require(GatewayRoute.find("0123456789ab.\(String(repeating: "0", count: 32))."))
        let reader = ActivityItemReader(
            roots: fixture.roots,
            photos: FixedOriginals(answer: .missing, access: FakeAccess(.granted)),
            contacts: FakeContactsSource(access: FakeAccess(.granted), cards: []),
            buildCalendar: { FakeCalendarSource(access: FakeAccess(.granted)) },
            buildReminders: { FakeRemindersSource(items: []) },
            time: ItemTimeText(zone: .gmt, locale: Locale(identifier: "en_AU"))
        )
        let model = ActivityItemsModel(
            references: sharing.references,
            links: sharing.links,
            downloads: RunningDownloads(),
            reader: reader,
            owner: owner,
            findAddress: { isOnline ? FileLinkAddress(origin: "https://mcp.example", route: route) : nil }
        )
        return Shared(sharing: sharing, model: model, biometric: biometric, seq: entry.seq)
    }

    @Test func aSharedFilesEntryHasTheFileAndAWorkingLink() async throws {
        let shared = try await share()
        defer { shared.sharing.fixture.delete() }
        let entry = try #require(shared.model.findEntry(seq: shared.seq))

        let readings = await shared.model.listReadings(entry)

        guard case .openable(let facts)? = readings.first else {
            Issue.record("The shared file can't be opened")
            return
        }
        #expect(facts.title == "a.txt")
        #expect(shared.model.findState(try shared.getLink(), nowMs: SharedFilesFixture.nowMs) == .working)
    }

    @Test func theLinkIsShownOnlyAfterTheFingerprintOrFace() async throws {
        let shared = try await share()
        defer { shared.sharing.fixture.delete() }
        let live = try #require(shared.sharing.links.listLive().first)

        guard case .url(let url) = await shared.model.show(try shared.getLink()) else {
            Issue.record("The link was not shown")
            return
        }

        #expect(url.contains(live.token))
        #expect(shared.biometric.askCount == 1)

        let refused = try await share(answer: .cancelled)
        defer { refused.sharing.fixture.delete() }
        #expect(await refused.model.show(try refused.getLink()) == .notProven(.notProven(.cancelled)))
    }

    @Test func aLinkIsNotShownWithoutAnAddress() async throws {
        let shared = try await share(isOnline: false)
        defer { shared.sharing.fixture.delete() }

        #expect(await shared.model.show(try shared.getLink()) == .offline)
    }

    @Test func endingALinkStopsItRecordsItAndNeedsNoProof() async throws {
        let shared = try await share()
        defer { shared.sharing.fixture.delete() }

        #expect(shared.model.end(try shared.getLink()))

        #expect(shared.sharing.links.listLive().isEmpty)
        #expect(shared.biometric.askCount == 0)
        let ended = FileLinkEnd(cause: .owner, atMs: SharedFilesFixture.nowMs)
        #expect(shared.model.findState(try shared.getLink(), nowMs: SharedFilesFixture.nowMs) == .ended(ended))
        let latest = try #require(shared.sharing.fixture.audit.recent(limit: 1).first)
        #expect(latest.action == OwnerAuditAction.filesEnded.key)
        #expect(latest.actor == OwnerAuditAction.ownerActor)
        #expect(await shared.model.show(try shared.getLink()) == .ended)
    }
}
