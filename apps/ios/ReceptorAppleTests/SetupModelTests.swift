import ReceptorCore
import Testing
@testable import Receptor

@MainActor
final class SetupModelTests {
    private let temporary: TemporaryFolder
    private let assembly: AppAssembly

    init() throws {
        temporary = try TemporaryFolder()
        assembly = AppAssembly(folder: temporary.folder, providers: [])
    }

    deinit {
        temporary.delete()
    }

    private var setup: SetupModel { assembly.setup }
    private var owner: OwnerModel { assembly.model }

    private var page: SetupPage? {
        setup.facts.map(SetupPage.decide)
    }

    private func chooseClaude() {
        setup.change { $0.showing(SetupQuestion.all.first).choosing(.pickedQuestion) }
        setup.change { $0.choosing(.app(.claude)) }
    }

    @Test func aFirstLaunchStartsAtTheQuestionAndBackReturnsToIt() {
        #expect(setup.isFirstLaunch)
        #expect(page == .question)
        #expect(setup.pushedStops.isEmpty)

        chooseClaude()
        #expect(setup.pushedStops == [1, 2])

        setup.keepPushed(1)
        #expect(page == .chooseApp)
        setup.keepPushed(0)
        #expect(page == .question)
        #expect(setup.isFirstLaunch)
        #expect(setup.facts?.attempt.shownQuestion == SetupQuestion.all.first)
    }

    @Test func finishLaterKeepsThePlaceAndBackThenReturnsHome() {
        chooseClaude()
        let place = page
        owner.finishSetupLater()
        #expect(setup.facts == nil)
        #expect(setup.pushedStops.isEmpty)
        #expect(owner.setupPlace.laterAttempt?.cardTitle == "Finish connecting Claude")

        owner.continueSetup()
        #expect(page == place)
        #expect(!setup.isFirstLaunch)
        #expect(setup.pushedStops == [0, 1, 2])

        setup.keepPushed(1)
        #expect(page == .question)
        setup.keepPushed(0)
        #expect(setup.facts == nil)
        #expect(owner.setupPlace.laterAttempt?.cardTitle == "Finish setting up")
    }

    @Test func aLaterAppStartsAtTheAppsAndBackLeavesNothingBehind() {
        #expect(owner.ownerStore.save(.initial.with(hasFinishedWelcome: true)))
        owner.refresh()
        #expect(setup.facts == nil)

        owner.chooseAnotherApp()
        #expect(page == .chooseApp)
        setup.change { $0.choosing(.app(.chatGpt)) }
        #expect(setup.pushedStops == [0, 1])
        #expect(setup.facts?.attempt.question == nil)

        setup.keepPushed(0)
        #expect(setup.facts == nil)
        #expect(owner.setupPlace == .empty)
    }

    @Test func pausedIsSaidOnThePageItStops() {
        chooseClaude()
        #expect(owner.ownerStore.save(owner.state.with(pause: .paused(atMs: 1))))
        owner.refresh()
        #expect(page == .paused)
    }
}
