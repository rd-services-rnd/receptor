import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct OpenAccessRoundTests {
    @Test func openingAsksForEachSwitchThatIsOnOneAfterAnother() async throws {
        let fixture = try AskOnSwitchFixture(exceptions: [.photos: FakeAccess(.granted), .files: FakeAccess(.granted)])
        defer { fixture.temporary.delete() }
        fixture.save(OwnerFixture.buildState(device: [.location, .photos, .contacts, .files]))

        await fixture.buildRound().run()

        #expect(fixture.askedInOrder == [.contacts, .location])
        #expect(fixture.totalAsks == 2)
        #expect(fixture.biometric.askCount == 0)
    }

    @Test func aLocationAnswerThatEndsIsNotAskedForAgainAfterARestart() async throws {
        let fixture = try AskOnSwitchFixture(afterAsk: .notAsked)
        defer { fixture.temporary.delete() }
        fixture.save(OwnerFixture.buildState(device: [.location]))

        await fixture.buildRound().run()
        await fixture.buildRound().run()

        #expect(fixture.countAsks(.location) == 1)
    }

    @Test func turningTheSwitchOnAgainLetsTheNextOpenAsk() async throws {
        let location = FakeAccess(.notAsked, afterAsk: .granted)
        let fixture = try AskOnSwitchFixture(exceptions: [.location: location])
        defer { fixture.temporary.delete() }
        fixture.save(OwnerFixture.buildState(device: [.location]))
        let round = fixture.buildRound()
        await round.run()
        location.returnToNotAsked()
        await round.run()
        #expect(location.askCount == 1)

        #expect(await fixture.model.stopSharing(.location) == .proven)
        #expect(await fixture.model.shareAbility(.location, with: AgentChoices()) == .proven)
        #expect(location.askCount == 2)
        location.returnToNotAsked()
        await round.run()

        #expect(location.askCount == 3)
    }

    @Test func aRefusalLeavesTheSwitchOn() async throws {
        let fixture = try AskOnSwitchFixture(afterAsk: .denied)
        defer { fixture.temporary.delete() }
        fixture.save(OwnerFixture.buildState(device: [.camera]))

        await fixture.buildRound().run()

        #expect(fixture.countAsks(.camera) == 1)
        #expect(fixture.answerCount == 1)
        #expect(fixture.model.state.usableDeviceAbilities == [.camera])
    }

    @Test func nothingIsAskedWhilePaused() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.save(OwnerFixture.buildState(pause: .paused(atMs: 1), device: [.camera]))

        await fixture.buildRound().run()

        #expect(fixture.totalAsks == 0)
    }

    @Test func pausingWhileReceptorIsNotYetActiveStopsTheQuestion() async throws {
        let fixture = try AskOnSwitchFixture(activity: [.inactive, .active])
        defer { fixture.temporary.delete() }
        fixture.save(OwnerFixture.buildState(device: [.camera]))
        fixture.whileInactive = { [unowned fixture] in
            fixture.save(OwnerFixture.buildState(pause: .paused(atMs: 1), device: [.camera]))
        }

        await fixture.buildRound().run()

        #expect(fixture.model.state.pause.isPaused)
        #expect(fixture.totalAsks == 0)
    }

    @Test func anAbilityTurnedOffWhileReceptorIsNotYetActiveIsNotAskedFor() async throws {
        let fixture = try AskOnSwitchFixture(activity: [.inactive, .active])
        defer { fixture.temporary.delete() }
        fixture.save(OwnerFixture.buildState(device: [.contacts, .camera]))
        fixture.whileInactive = { [unowned fixture] in
            fixture.save(OwnerFixture.buildState(device: [.camera]))
        }

        await fixture.buildRound().run()

        #expect(fixture.countAsks(.contacts) == 0)
        #expect(fixture.countAsks(.camera) == 1)
    }

    @Test func nothingIsAskedWhileAnythingCoversTheScreen() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.save(OwnerFixture.buildState(device: [.camera]))
        fixture.isScreenBusy = true

        await fixture.buildRound().run()
        #expect(fixture.totalAsks == 0)

        fixture.isScreenBusy = false
        await fixture.buildRound().run()
        #expect(fixture.countAsks(.camera) == 1)
    }

    @Test func nothingIsAskedWhileARequestWaits() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.save(OwnerFixture.buildState(device: [.camera]))
        fixture.model.pendingAsk = OwnerModelAskTests.buildAsk(id: "waiting")

        await fixture.buildRound().run()

        #expect(fixture.totalAsks == 0)
    }

    @Test func nothingIsAskedInTheBackground() async throws {
        let fixture = try AskOnSwitchFixture(activity: [.background])
        defer { fixture.temporary.delete() }
        fixture.save(OwnerFixture.buildState(device: [.camera]))

        await fixture.buildRound().run()

        #expect(fixture.totalAsks == 0)
    }

    @Test func appleHealthNeedsTheOwnersConsent() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.save(OwnerFixture.buildState(device: [.health], healthConsent: nil))
        await fixture.buildRound().run()
        #expect(fixture.totalAsks == 0)

        fixture.save(OwnerFixture.buildState(device: [.health]))
        await fixture.buildRound().run()
        #expect(fixture.countAsks(.health) == 1)
    }

    @Test func twoOpeningsAtOnceAskOnce() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.save(OwnerFixture.buildState(device: [.camera]))
        let round = fixture.buildRound()

        async let first: Void = round.run()
        async let second: Void = round.run()
        _ = await (first, second)

        #expect(fixture.countAsks(.camera) == 1)
    }
}
