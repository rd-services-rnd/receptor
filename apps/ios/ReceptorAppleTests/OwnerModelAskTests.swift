import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

@MainActor
struct OwnerModelAskTests {
    private static let nowMs: Int64 = 1_000_000

    @Test func approvingARequestThatIsNotShownAsksNothingAndKeepsTheShownOne() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let biometric = CountingBiometric()
        let model = Self.buildModel(folder: temporary.folder, biometric: biometric)
        let answer = Task { await model.ask(Self.buildAsk(id: "shown")) }
        while model.pendingAsk == nil {
            await Task.yield()
        }

        #expect(await model.approvePendingAsk(id: "other") == .notProven(.failed))
        #expect(biometric.askCount == 0)
        #expect(model.pendingAsk?.id == "shown")

        #expect(await model.approvePendingAsk(id: "shown") == .proven)
        #expect(await answer.value == .approved)
    }

    @Test func aNewWaitingRequestIsReportedOnceWithItsId() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let model = Self.buildModel(folder: temporary.folder, biometric: CountingBiometric())
        var started: [String] = []
        model.onAskStart = { started.append($0) }
        let answer = Task { await model.ask(Self.buildAsk(id: "waiting")) }
        while model.pendingAsk == nil {
            await Task.yield()
        }

        model.declinePendingAsk(id: "waiting")
        #expect(await answer.value == .declined)
        #expect(started == ["waiting"])
    }

    @Test func aPauseThatCannotBeSavedSaysSoAndStillDeclinesTheWaitingRequest() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        try Data("first".utf8).write(to: temporary.folder.fileUrl(.ownerUnreadable))
        try Data("second".utf8).write(to: temporary.folder.fileUrl(.owner))
        let model = Self.buildModel(folder: temporary.folder, biometric: CountingBiometric())
        let answer = Task { await model.ask(Self.buildAsk(id: "waiting")) }
        while model.pendingAsk == nil {
            await Task.yield()
        }

        #expect(await model.pauseEverything() == .notProven(.failed))
        #expect(!model.state.pause.isPaused)
        #expect(await answer.value == .declined)
    }

    @Test func theWidgetFileFollowsTheWaitingRequestAndThePause() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let model = Self.buildModel(folder: temporary.folder, biometric: CountingBiometric())
        let statusUrl = temporary.folder.fileUrl(.status)
        let request = Self.buildAsk(id: "waiting")

        #expect(try StatusSnapshot.parse(Data(contentsOf: statusUrl)) == StatusSnapshot(
            isPaused: false,
            requestExpiriesMs: [],
            updatedAtMs: Self.nowMs
        ))

        let answer = Task { await model.ask(request) }
        while model.pendingAsk == nil {
            await Task.yield()
        }

        #expect(try StatusSnapshot.parse(Data(contentsOf: statusUrl)).requestExpiriesMs == [request.expiresAtMs])

        #expect(await model.pauseEverything() == .proven)
        #expect(await answer.value == .declined)
        #expect(try StatusSnapshot.parse(Data(contentsOf: statusUrl)) == StatusSnapshot(
            isPaused: true,
            requestExpiriesMs: [],
            updatedAtMs: Self.nowMs
        ))
    }

    @Test func aDashboardPauseDeclinesTheWaitingRequestAndIsRecorded() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let model = Self.buildModel(folder: temporary.folder, biometric: CountingBiometric())
        let answer = Task { await model.ask(Self.buildAsk(id: "waiting")) }
        while model.pendingAsk == nil {
            await Task.yield()
        }

        #expect(model.applyRemote(.pause) == .applied)
        #expect(model.state.pause.isPaused)
        #expect(await answer.value == .declined)
        #expect(model.activity.contains { $0.action == OwnerAuditAction.remotePause.key })
        #expect(model.applyRemote(.pause) == .applied)
        #expect(model.activity.filter { $0.action == OwnerAuditAction.remotePause.key }.count == 1)
    }

    @Test func aDashboardNarrowingThatChangesNothingIsStillRecorded() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let model = Self.buildModel(folder: temporary.folder, biometric: CountingBiometric())
        let unknown = try ConnectionRef.parse("c9")

        #expect(model.applyRemote(.pauseAgent(unknown)) == .applied)
        #expect(model.applyRemote(.disconnectAll) == .applied)
        #expect(model.activity.contains {
            $0.action == OwnerAuditAction.remotePauseAgent.key && $0.outcome == RemoteNarrowing.noSuchConnectionOutcome
        })
        #expect(model.activity.contains { $0.action == OwnerAuditAction.remoteDisconnectAll.key })
    }

    private static func buildModel(folder: StorageFolder, biometric: CountingBiometric) -> OwnerModel {
        let clock = FixedClock(nowValueMs: nowMs)
        return OwnerModel(
            ownerStore: FileOwnerStore(folder: folder),
            oauthStore: FileOAuthStore(folder: folder),
            audit: AuditLog(store: FileAuditStore(folder: folder), clock: clock),
            biometric: biometric,
            clock: clock,
            status: FileStatusPublisher(folder: folder)
        )
    }

    static func buildAsk(id: String) -> CommandAsk {
        CommandAsk(
            id: id,
            question: OwnerQuestion(
                command: .contactsSearch,
                abilities: [.contacts],
                requestLine: "receptor contacts search Kate",
                auditLine: "receptor contacts search Kate"
            ),
            caller: CommandCaller(connectionId: "c1", agentName: "Claude on the laptop", deadline: CallDeadline(arrivedAtMs: nowMs))
        )
    }
}

final class CountingBiometric: BiometricAsking, @unchecked Sendable {
    private let lock = NSLock()
    private let answer: BiometricOutcome
    private var count = 0

    init(answer: BiometricOutcome = .approved) {
        self.answer = answer
    }

    var askCount: Int {
        lock.withLock { count }
    }

    func findBiometry() -> Biometry? {
        .faceId
    }

    func ask(reason: String) async -> BiometricOutcome {
        lock.withLock { count += 1 }
        return answer
    }
}

extension OwnerModelAskTests {
    @Test(arguments: [true, false])
    func aPhoneRequestAndItsAnswerAppearOnceInActivity(expired: Bool) throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let model = Self.buildModel(folder: temporary.folder, biometric: CountingBiometric())
        let pending = PendingAuthorization(
            id: "pending", clientId: "client", clientName: "Claude", redirectUri: "https://example.org",
            createdAt: Self.nowMs - 1000, match: MatchNumber.build(ids: SystemIds.shared),
            phoneName: "Pixel", expiresAtMs: Self.nowMs + (expired ? 0 : 1000)
        )
        model.showSignIn(pending)
        model.declineSignIn(id: "other")
        #expect((model.pendingSignIn == nil) == expired)
        model.declineSignIn(id: pending.id)
        model.expireSignInIfNeeded()
        let entries = model.audit.recent(limit: 10)
        #expect(entries.count == 2)
        #expect(entries.last?.detail == "Add Pixel to Claude?")
        let answer = try #require(entries.first)
        let line = ActivityLine.build(answer, agentName: nil)
        #expect(line.title == "Add Pixel to Claude")
        #expect(line.outcomeNote == (expired ? "No answer in time" : "Declined"))
    }
}

extension OwnerModelAskTests {
    @Test(arguments: [true, false])
    func signingOutRefreshesTheRowEvenIfTheTokenAlreadyExpired(expired: Bool) throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let model = Self.buildModel(folder: temporary.folder, biometric: CountingBiometric())
        let clock = FixedClock(nowValueMs: Self.nowMs)
        let store = model.oauthStore
        model.authority = AuthServer(
            store: store, clock: clock, onPending: { _ in }, ids: SystemIds.shared,
            recordInputFailure: { _ in }, pairing: PairingWindow(clock: clock)
        )
        let connection = Connection(id: "c1", clientId: "app", clientName: "Claude", redirectUri: "https://example.org",
                                    grant: "grant", createdAt: 0, lastUsedAt: 0, path: .receptorAddress)
        store.saveConnection(connection)
        store.saveToken(OAuthStoreScenario.buildToken("token", kind: .refresh, connection: "c1", expiresAt: .max))
        let choices = OwnerFixture.buildState()
        #expect(model.ownerStore.save(choices))
        model.refresh()
        #expect(model.findAgent(connection.id)?.signIn == .active)
        let ref = try #require(connection.hostedRef)
        if expired {
            store.saveToken(OAuthStoreScenario.buildToken("token", kind: .refresh, connection: "c1", expiresAt: Self.nowMs - 1))
        }
        #expect(model.applyRemote(.signOut(ref)) == .applied)
        #expect(store.findToken(tokenHash: "token") == nil)
        #expect(model.findAgent(connection.id)?.signIn == .signedOut)
        #expect(store.findConnection(id: "c1") == connection)
        #expect(model.ownerStore.find() == choices)
        #expect(model.applyRemote(.signOut(ref)) == .applied)
        #expect(model.activity.filter { $0.action == "signin.ended" }.count == (expired ? 0 : 1))
    }

    @Test func agentsKeepTheirPlaceWhenOneIsUsed() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let model = Self.buildModel(folder: temporary.folder, biometric: CountingBiometric())
        let clock = FixedClock(nowValueMs: Self.nowMs)
        let authority = AuthServer(
            store: model.oauthStore, clock: clock, onPending: { _ in }, ids: SystemIds.shared,
            recordInputFailure: { _ in }, pairing: PairingWindow(clock: clock)
        )
        model.authority = authority
        let access = try #require(OwnerFixture.buildState().findAgent("c1"))
        for (createdAt, id) in ["old", "new"].enumerated() {
            model.oauthStore.saveConnection(Connection(
                id: id, clientId: id, clientName: id, redirectUri: "https://example.org",
                grant: id, createdAt: Int64(createdAt), lastUsedAt: Int64(createdAt)
            ))
        }
        #expect(model.ownerStore.save(OwnerFixture.buildState().with(agents: ["old": access, "new": access])))
        model.refresh()
        #expect(model.agents.map(\.id) == ["new", "old"])

        authority.recordCallUse(connectionId: "old")
        model.refresh()

        #expect(model.agents.map(\.id) == ["new", "old"])
        #expect(model.findAgent("old")?.lastUsedAtMs == Self.nowMs)
    }
}
