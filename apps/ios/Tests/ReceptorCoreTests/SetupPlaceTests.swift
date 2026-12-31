import Foundation
import Testing
@testable import ReceptorCore

@Suite struct SetupPlaceTests {
    private func restore(_ place: SetupPlace) throws -> SetupPlace {
        try VersionedFile.parse(VersionedFile.build(place), as: SetupPlace.self)
    }

    private func upgrade(_ content: String) throws -> SetupPlace {
        try VersionedFile.parse(Data(#"{"content":\#(content),"version":1}"#.utf8), as: SetupPlace.self)
    }

    @Test func everyPlaceIsTheSameAfterARestart() throws {
        let request = SetupFixture.request
        let requests = [
            request, request.approving(SetupFixture.buildApproval()), request.ending(.wrongNumber),
        ]
        for attempt in SetupFixture.attempts {
            for place in [SetupPlace.empty.opening(attempt), .empty.opening(attempt).puttingOff()] {
                #expect(try restore(place) == place)
            }
        }
        for request in requests {
            let place = SetupPlace.empty.opening(SetupFixture.claude.withRequest(request))
            #expect(try restore(place) == place)
        }
        let done = SetupPlace.empty.opening(SetupFixture.claude).finishing(connectionId: "c1")
        #expect(try restore(done) == done)
        #expect(try restore(.empty) == .empty)
    }

    @Test func closingReceptorNeverChangesThePage() throws {
        for attempt in SetupFixture.attempts {
            let restored = try #require(try restore(.empty.opening(attempt)).findShownAttempt(isSetUp: attempt.start == .home))
            for facts in SetupFixture.listFacts(for: attempt) {
                #expect(SetupPage.decide(facts.with(restored)) == SetupPage.decide(facts))
            }
        }
        let fromHome = SetupAttempt.home.choosing(.app(.chatGpt)).choosing(.computer)
        let restored = try #require(try restore(.empty.opening(fromHome)).findShownAttempt(isSetUp: true))
        #expect(SetupPage.decide(SetupFixture.build(restored)) == .connect(app: .chatGpt, url: SetupFixture.url))
        #expect(restored.isOnComputer)
    }

    @Test func aRequestForTheUnfinishedAppTakesThePlaceOfContinue() {
        let later = SetupPlace.empty.opening(SetupFixture.claude).puttingOff()
        #expect(later.findAttemptToContinue(waitingClients: []) == later.laterAttempt)
        #expect(later.findAttemptToContinue(waitingClients: ["ChatGPT"]) == later.laterAttempt)
        #expect(later.findAttemptToContinue(waitingClients: ["ChatGPT", "Claude"]) == nil)
        #expect(SetupPlace.empty.opening(SetupFixture.claude).findAttemptToContinue(waitingClients: []) == nil)
    }

    @Test func onlyAnotherAppBeingSetUpCountsBesidesAConnectedOne() {
        #expect(!SetupPlace.empty.isSettingUp(besides: "c1"))
        #expect(!SetupPlace.empty.opening(.home).isSettingUp(besides: "c1"))
        #expect(SetupPlace.empty.opening(SetupFixture.claude).puttingOff().isSettingUp(besides: "c1"))
        let again = SetupPlace.empty.opening(.reconnect(agentId: "c1", app: .claude))
        #expect(!again.isSettingUp(besides: "c1"))
        #expect(again.isSettingUp(besides: "c2"))
    }

    @Test func aNewOwnerStartsAtTheFirstPageAndAnOwnerWhoIsSetUpDoesNot() {
        #expect(SetupPlace.empty.findShownAttempt(isSetUp: false) == .firstLaunch)
        #expect(SetupPlace.empty.findShownAttempt(isSetUp: true) == nil)
    }

    @Test(arguments: [false, true])
    func finishLaterShowsHomeAndContinueGoesToTheSamePlace(isSetUp: Bool) throws {
        let place = try restore(SetupPlace.empty.opening(SetupFixture.claude.choosing(.computer)).puttingOff())
        #expect(place.findShownAttempt(isSetUp: isSetUp) == nil)

        let shown = try #require(place.continuing().findShownAttempt(isSetUp: isSetUp))
        #expect(shown.choices == SetupFixture.claude.choosing(.computer).choices)
        #expect(shown.question == SetupQuestion.all.first)
    }

    @Test func theFirstPageLeadsHomeOnlyWhenItWasOpenedFromThere() {
        let place = SetupPlace.empty.opening(SetupFixture.first)
        #expect(place.attempt?.start == .firstLaunch)
        #expect(place.puttingOff().continuing().attempt?.start == .question)
        #expect(SetupPage.decide(SetupFixture.build(SetupFixture.first.openingFromHome())) == .question)
    }

    @Test func leavingKeepsAFirstSetUpAndDropsALaterOne() {
        #expect(SetupPlace.empty.opening(SetupFixture.first).leaving().laterAttempt != nil)
        #expect(SetupPlace.empty.opening(.home).leaving() == .empty)
    }

    @Test func onlyTheCurrentRequestChangesThePlace() {
        let place = SetupPlace.empty.opening(SetupFixture.claude).asking(SetupFixture.request)
        #expect(place.changingRequest("earlier") { $0.ending(.refused) } == place)
        #expect(place.changingRequest("p1") { $0.ending(.refused) }.attempt?.currentRequest?.ending == .refused)
        let again = place.asking(.open(id: "p2", app: .claude, name: "Claude"))
        #expect(again.changingRequest("p1") { $0.ending(.refused) } == again)
    }

    @Test func choosingAnotherAppLeavesTheEarlierRequestBehind() {
        let asked = SetupFixture.claude.withRequest(SetupFixture.request)
        #expect(asked.choosing(.computer).currentRequest == SetupFixture.request)
        #expect(asked.choosing(.app(.chatGpt)).request == nil)
    }

    @Test(arguments: [false, true])
    func aRequestLeftOpenWhenReceptorClosedHasEndedAndKeepsItsPage(isSetUp: Bool) throws {
        let place = try restore(SetupPlace.empty.opening(SetupFixture.claude).asking(SetupFixture.request))
        let checked = place.checkingRequest(findConnection: { _ in nil }, nowMs: SetupFixture.nowMs)
            .settling(isSetUp: isSetUp, agents: [])
        let shown = try #require(checked.findShownAttempt(isSetUp: isSetUp))
        #expect(shown.currentRequest?.ending == .ranOut)
        #expect(shown.choices == SetupFixture.claude.choices)
    }

    @Test(arguments: [Int64(0), AuthServer.codeTtlMs + 1])
    func anApprovedAppThatHasNotSignedInKeepsItsPageAndThenSaysSo(afterMs: Int64) throws {
        let request = SetupFixture.request.approving(SetupFixture.buildApproval())
        let place = try restore(SetupPlace.empty.opening(SetupFixture.claude).asking(request))
        let agents = [SetupAgent(connectionId: "c1", app: .claude, isSignedIn: false)]
        let checked = place.checkingRequest(findConnection: { _ in nil }, nowMs: SetupFixture.nowMs + afterMs)
            .settling(isSetUp: true, agents: agents)
        #expect(checked.findShownAttempt(isSetUp: true)?.currentRequest?.ending == (afterMs == 0 ? nil : .notFinished))
    }

    @Test func anAppThatSignedInWhileReceptorWasClosedIsConnected() throws {
        let request = SetupFixture.request.approving(SetupFixture.buildApproval())
        let place = try restore(SetupPlace.empty.opening(SetupFixture.claude).asking(request))
        let checked = place.checkingRequest(
            findConnection: { SetupFixture.buildConnection(id: $0, signedInAt: 1) }, nowMs: SetupFixture.nowMs
        )
        #expect(checked.attempt == nil)
        #expect(checked.waitingQuestion?.connectionId == "c1")
    }

    @Test func aLaterAppKeepsTheFirstAppsQuestion() {
        let first = SetupPlace.empty.opening(SetupFixture.claude).finishing(connectionId: "claude")
        #expect(first.waitingQuestion?.question == SetupQuestion.all.first)

        let later = first.opening(SetupAttempt.home.choosing(.app(.chatGpt)))
        #expect(later.attempt?.question == nil)
        #expect(later.finishing(connectionId: "chatgpt").waitingQuestion == first.waitingQuestion)
        #expect(later.puttingOff().waitingQuestion == first.waitingQuestion)
        #expect(later.finishing(connectionId: "chatgpt").forgettingQuestion(of: "chatgpt").waitingQuestion == first.waitingQuestion)
        #expect(later.forgettingQuestion(of: "claude").waitingQuestion == nil)
        #expect(later.forgettingQuestion(of: "claude").attempt == later.attempt)
    }

    @Test func anUpdatePartWayOpensWhereTheEarlierBuildWould() throws {
        let stored = try VectorFiles.loadData("setup-progress-v1.json")
        let place = try VersionedFile.parse(stored, as: SetupPlace.self)

        #expect(place.attempt?.app == .claude)
        #expect(place.attempt?.question == SetupQuestion.all.first)
        #expect(try restore(place) == place)
        #expect(place.settling(isSetUp: false, agents: []) == place)
    }

    @Test func anUpdateBeforeAnAppWasChosenAsksForTheApp() throws {
        for content in [#"{"isStarted":true}"#, #"{"isStarted":true,"questionId":"gone"}"#] {
            let attempt = try #require(try upgrade(content).attempt)
            #expect(attempt.question == nil)
            #expect(SetupPage.decide(SetupFixture.build(attempt)) == .chooseApp)
        }
        #expect(try upgrade(#"{"isStarted":false}"#) == .empty)
    }

    @Test func anUpdateAfterConnectingKeepsOnlyTheQuestion() throws {
        let place = try VersionedFile.parse(VectorFiles.loadData("setup-progress-v1.json"), as: SetupPlace.self)
        let settled = place.settling(isSetUp: true, agents: [
            SetupAgent(connectionId: "c0", app: .chatGpt, isSignedIn: true),
            SetupAgent(connectionId: "c1", app: .claude, isSignedIn: true),
        ])
        #expect(settled.attempt == nil)
        #expect(settled.waitingQuestion == WaitingQuestion(connectionId: "c1", question: SetupQuestion.all.first))
    }

    @Test func anUpdateAfterApprovingAnAppThatNeverConnectedStaysOnHomeWithContinue() throws {
        let place = try VersionedFile.parse(VectorFiles.loadData("setup-progress-v1.json"), as: SetupPlace.self)
        let settled = place.settling(isSetUp: true, agents: [SetupAgent(connectionId: "c1", app: .claude, isSignedIn: false)])
        #expect(settled.findShownAttempt(isSetUp: true) == nil)
        #expect(settled.continuing().attempt?.app == .claude)
    }

    @Test(arguments: [#"{"isStarted":false}"#, #"{"isStarted":true}"#, #"{"app":"claude","isStarted":true,"questionId":"recent-steps"}"#])
    func anOwnerWhoFinishedAndHasNoAppStaysOnHomeAfterTheUpdate(stored: String) throws {
        let settled = try upgrade(stored).settling(isSetUp: true, agents: [])
        #expect(settled == .empty)
        #expect(settled.findShownAttempt(isSetUp: true) == nil)
    }

    @Test func aQuestionFromBeforeQuestionsEndedGoesOnceSetUpIsOver() throws {
        let place = try upgrade(#"{"app":"claude","isStarted":true,"questionId":"recent-steps"}"#)
        let agents = [SetupAgent(connectionId: "c1", app: .claude, isSignedIn: true)]
        #expect(place.settling(isSetUp: true, agents: agents) == .empty)
        #expect(place.attempt?.question?.id == "recent-steps")
    }

    @Test func aVersionNobodyKnowsIsStillRefused() {
        #expect(throws: VersionedFileError.unknownVersion(0)) {
            try VersionedFile.parse(Data(#"{"content":{"isStarted":true},"version":0}"#.utf8), as: SetupPlace.self)
        }
    }
}
