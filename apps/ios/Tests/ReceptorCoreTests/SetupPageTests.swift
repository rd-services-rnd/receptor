import Testing
@testable import ReceptorCore

@Suite struct SetupPageTests {
    private struct Shown: Equatable {
        let page: SetupPage
        let steps: [Bool]

        init(_ facts: SetupFacts) {
            page = .decide(facts)
            guard case .connect = page else {
                steps = []
                return
            }
            let attempt = facts.attempt
            steps = [
                attempt.isOnComputer, attempt.isPickingPhone,
                attempt.isAlreadyAdded(asServerSays: true), attempt.isAlreadyAdded(asServerSays: false),
            ]
        }
    }

    @Test func thePagesComeInOneOrder() {
        let none = SetupFixture.first
        let app = SetupFixture.claude
        let signedOut = SetupFixture.signedOut
        #expect(SetupPage.decide(SetupFixture.build(none, signedOut)) == .question)
        #expect(SetupPage.decide(SetupFixture.build(SetupFixture.asked, signedOut)) == .chooseApp)
        #expect(SetupPage.decide(SetupFixture.build(app, signedOut)) == .signIn)
        #expect(SetupPage.decide(SetupFixture.build(app, .gettingAddress)) == .link)
        #expect(SetupPage.decide(SetupFixture.build(app, isSharingAllowed: false, areNoticesUndecided: true)) == .allowSharing)
        #expect(SetupPage.decide(SetupFixture.build(app, areNoticesUndecided: true)) == .offerNotices(app: .claude))
        #expect(SetupPage.decide(SetupFixture.build(app)) == .connect(app: .claude, url: SetupFixture.url))
    }

    @Test func nothingIsAskedBeforeTheChoicesItNeeds() {
        for facts in SetupFixture.everything {
            let page = SetupPage.decide(facts)
            let attempt = facts.attempt
            switch page {
            case .question:
                #expect(attempt.isFirstSetUp && attempt.question == nil && !attempt.choices.contains(.helpMeChoose))
            case .chooseApp:
                #expect(attempt.app == nil)
            case .signIn, .link:
                #expect(!facts.progress.isLinked)
            case .paused:
                #expect(facts.isPaused)
            case .allowSharing:
                #expect(facts.progress.isLinked && attempt.app != nil && !facts.isSharingAllowed)
            case .offerNotices(let app):
                #expect(facts.progress.isLinked && attempt.app == app && facts.isSharingAllowed && facts.areNoticesUndecided)
            case .connect(let app, _):
                #expect(facts.progress.isLinked && attempt.app == app && facts.isSharingAllowed && !facts.isPaused)
            }
        }
    }

    @Test func everyBackShowsSomethingElseOrLeaves() {
        for facts in SetupFixture.everything {
            guard let earlier = facts.goingBack() else {
                #expect(facts.stops.count == 1)
                continue
            }
            #expect(Shown(facts) != Shown(facts.keeping(earlier.choices.count)))
            #expect(facts.keeping(earlier.choices.count).attempt == earlier)
        }
    }

    @Test func goingBackAgainAndAgainAlwaysLeaves() {
        for facts in SetupFixture.everything {
            var attempt: SetupAttempt? = facts.attempt
            var taps = 0
            while let current = attempt, taps < 10 {
                attempt = SetupFixture.build(
                    current, facts.progress, isPaused: facts.isPaused,
                    isSharingAllowed: facts.isSharingAllowed, areNoticesUndecided: facts.areNoticesUndecided
                ).goingBack()
                taps += 1
            }
            #expect(taps <= 5)
        }
    }

    @Test(arguments: SetupFixture.progresses)
    func backFromAnyPageAfterTheAppGoesToTheAppThenTheQuestion(progress: HostedAddressProgress) throws {
        let toApps = try #require(SetupFixture.build(SetupFixture.claude, progress).goingBack())
        #expect(SetupPage.decide(SetupFixture.build(toApps, progress)) == .chooseApp)
        let toQuestion = try #require(SetupFixture.build(toApps, progress).goingBack())
        #expect(SetupPage.decide(SetupFixture.build(toQuestion, progress)) == .question)
        #expect(toQuestion.shownQuestion == SetupQuestion.all.first)
        #expect(SetupFixture.build(toQuestion, progress).goingBack() == nil)
    }

    @Test(arguments: SetupFixture.progresses)
    func signingInFirstComesBackToTheFirstPageWithItsQuestion(progress: HostedAddressProgress) {
        let attempt = SetupFixture.first.choosing(.signInFirst)
        let page = SetupPage.decide(SetupFixture.build(attempt, progress))
        #expect(progress.isLinked ? page == .question : [.signIn, .link].contains(page))
        #expect(attempt.shownQuestion == SetupQuestion.all.first)
        #expect(attempt.choosing(.pickedQuestion).choices == [.pickedQuestion])
    }

    @Test func pausedIsSaidOnlyWhereItStopsProgress() {
        for facts in SetupFixture.everything where facts.isPaused {
            #expect([.question, .chooseApp, .paused].contains(SetupPage.decide(facts)))
        }
    }

    @Test func reconnectingGoesStraightToItsStepsAndBackLeaves() {
        let attempt = SetupAttempt.reconnect(agentId: "a", app: .claude)
        let facts = SetupFixture.build(attempt, areNoticesUndecided: true)
        #expect(SetupPage.decide(facts) == .connect(app: .claude, url: SetupFixture.url))
        #expect(attempt.isAlreadyAdded(asServerSays: false))
        #expect(facts.goingBack() == nil)
    }

    @Test func finishLaterIsOfferedFromSigningInOnwards() {
        let early: [SetupPage] = [.question, .chooseApp]
        let later: [SetupPage] = [
            .paused, .signIn, .link, .allowSharing, .offerNotices(app: .claude), .connect(app: .claude, url: SetupFixture.url),
        ]
        #expect((early + later).filter(\.canFinishLater) == later)
    }

    @Test func everyPageBeneathIsTheOneBackShows() {
        for facts in SetupFixture.everything {
            for stop in facts.stops {
                #expect(facts.goingBack(to: stop) == facts.keeping(stop).attempt)
                #expect(facts.keeping(stop).stops.last == stop)
            }
        }
    }

    @Test func eachSwitchOnTheStepsIsUndoneByItself() {
        let steps = SetupFixture.claude
        #expect(steps.switchingComputer().isOnComputer)
        #expect(steps.switchingComputer().switchingComputer() == steps)
        for isAdded in [false, true] {
            let switched = steps.switchingHistory(asServerSays: isAdded)
            #expect(switched.isAlreadyAdded(asServerSays: isAdded) != isAdded)
            #expect(switched.switchingHistory(asServerSays: isAdded) == steps)
        }
    }

    @Test func connectingAgainHasNoFinishLaterBecauseItsAgentSaysSoOnHome() {
        let again = SetupAttempt.reconnect(agentId: "a", app: .claude)
        #expect(SetupFixture.listFacts(for: again).filter(\.canFinishLater).isEmpty)
        #expect(SetupPlace.empty.opening(again).puttingOff() == .empty)
    }

    @Test func onlyTheChosenAppFinishesTheAttempt() {
        #expect(SetupFixture.claude.isFor(clientName: "Claude"))
        #expect(!SetupFixture.claude.isFor(clientName: "ChatGPT"))
        #expect(SetupAttempt.home.choosing(.app(.other)).isFor(clientName: "ChatGPT"))
        #expect(SetupFixture.asked.isFor(clientName: "ChatGPT"))
        #expect(!SetupAttempt.home.isFor(clientName: "ChatGPT"))
    }

    @Test func theCardNamesTheAppOnceItIsChosen() {
        #expect(SetupFixture.asked.cardTitle == "Finish setting up")
        #expect(SetupFixture.claude.cardTitle == "Finish connecting Claude")
        #expect(SetupFixture.claude.choosing(.app(.other)).cardTitle == "Finish connecting your AI app")
    }

    @Test func thePersonCanDisagreeWithTheServerAboutHavingAddedReceptor() {
        let attempt = SetupFixture.claude
        #expect(attempt.isAlreadyAdded(asServerSays: true))
        #expect(!attempt.isAlreadyAdded(asServerSays: false))
        #expect(attempt.choosing(.alreadyAdded).isAlreadyAdded(asServerSays: false))
        #expect(!attempt.choosing(.firstTime).isAlreadyAdded(asServerSays: true))
    }
}
