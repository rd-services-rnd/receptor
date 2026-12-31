import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct SetupSignInTests {
    private let fixture: AskOnSwitchFixture

    init() throws {
        fixture = try AskOnSwitchFixture()
    }

    private var model: OwnerModel { fixture.model }
    private var request: SetupRequest? { model.setupPlace.attempt?.currentRequest }

    @discardableResult
    private func ask(
        _ name: String, id: String, leftMs: Int64 = 60_000, isStartedHere: Bool = false
    ) -> PendingAuthorization {
        let pending = PendingAuthorization(
            id: id, clientId: "client", clientName: name, redirectUri: "https://example.org",
            createdAt: model.clock.nowMs(), match: MatchNumber.build(ids: SystemIds.shared),
            path: .receptorAddress, expiresAtMs: model.clock.nowMs() + leftMs, isStartedHere: isStartedHere
        )
        model.showSignIn(pending)
        return pending
    }

    @Test func closingTheApprovalIsNotARefusal() {
        defer { fixture.temporary.delete() }
        fixture.startSetup(nil, app: .claude)
        let pending = ask("Claude", id: "first")
        #expect(model.shownSignIn == pending)

        model.shownSignIn = nil

        #expect(model.findOpenSignIn("first")?.pending == pending)
        #expect(request?.state == .open)
        #expect(model.audit.recent(limit: 5).isEmpty)
    }

    @Test func aRequestShowsNoCardBehindItsApprovalAndTakesThePlaceOfContinue() {
        defer { fixture.temporary.delete() }
        fixture.startSetup(nil, app: .claude)
        ask("ChatGPT", id: "other")
        #expect(model.waitingSignIns.map(\.id) == ["other"])
        ask("Claude", id: "first")
        #expect(model.waitingSignIns.isEmpty)

        model.shownSignIn = nil
        model.finishSetupLater()
        #expect(model.waitingSignIns.map(\.id) == ["other", "first"])
        #expect(model.setupToContinue == nil)

        model.declineSignIn(id: "first")
        #expect(model.setupToContinue?.app == .claude)
    }

    @Test func aWaitingRequestSaysWhatItIsFor() {
        defer { fixture.temporary.delete() }
        #expect(ask("Claude", id: "first").waitingTitle == "Claude is waiting for you")
        #expect(ask("Claude", id: "own", isStartedHere: true).waitingTitle == "Add this \(DeviceWord.model) to Claude?")
    }

    @Test func anotherAppWaitsWithoutPushingTheStepAside() {
        defer { fixture.temporary.delete() }
        fixture.startSetup(nil, app: .claude)
        let before = model.shownSetup

        ask("ChatGPT", id: "other")
        #expect(model.shownSignIn == nil)
        #expect(model.shownSetup == before)
        #expect(model.openSignIns.map(\.id) == ["other"])

        let own = ask("Claude", id: "own")
        ask("Codex", id: "third")
        #expect(model.shownSignIn == own)
        #expect(request?.id == "own")

        model.declineSignIn(id: "other")
        #expect(model.openSignIns.map(\.id) == ["own", "third"])
        #expect(request?.state == .open)
    }

    @Test func aRequestIsShownAtOnceWhileNoAppIsChosen() {
        defer { fixture.temporary.delete() }
        let pending = ask("ChatGPT", id: "early")
        #expect(model.shownSetup?.app == nil)
        #expect(model.shownSignIn == pending)
    }

    @Test func askingAgainReplacesTheEarlierRequest() {
        defer { fixture.temporary.delete() }
        fixture.startSetup(nil, app: .claude)
        ask("Claude", id: "first")
        let second = ask("Claude", id: "second")

        #expect(model.openSignIns.map(\.id) == ["second"])
        #expect(model.shownSignIn == second)
        #expect(request?.id == "second")

        model.declineSignIn(id: "first")
        #expect(request?.state == .open)
    }

    @Test(arguments: [SetupEnding.refused, .wrongNumber])
    func anAnswerEndsOnThePageThatAsked(ending: SetupEnding) {
        defer { fixture.temporary.delete() }
        fixture.startSetup(nil, app: .claude)
        ask("Claude", id: "first")
        model.declineSignIn(id: "first", ending: ending)

        #expect(request?.ending == ending)
        #expect(model.shownSignIn == nil)
        #expect(model.openSignIns.isEmpty)
    }

    @Test func runningOutEndsOnThePageThatAsked() {
        defer { fixture.temporary.delete() }
        fixture.startSetup(nil, app: .claude)
        ask("Claude", id: "late", leftMs: 0)
        #expect(request?.ending == .ranOut)
        #expect(model.shownSignIn == nil)
    }

    @Test func aRequestBringsBackTheSetUpThatWasPutOff() {
        defer { fixture.temporary.delete() }
        fixture.startSetup(nil, app: .claude)
        model.finishSetupLater()
        #expect(model.setupPlace.isPutOff)

        let pending = ask("Claude", id: "first")
        #expect(!model.setupPlace.isPutOff)
        #expect(request?.id == "first")
        #expect(model.shownSignIn == pending)
    }

    @Test func aRequestLostWithTheAppHasEndedWhenItOpensAgain() {
        defer { fixture.temporary.delete() }
        fixture.startSetup(nil, app: .claude)
        ask("Claude", id: "first")

        model.setupStore = fixture.buildSetupStore()

        #expect(model.shownSetup?.app == .claude)
        #expect(request?.ending == .ranOut)
    }
}
