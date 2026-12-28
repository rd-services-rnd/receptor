import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct ShareAbilityTests {
    @Test func sharingWithSeveralAgentsAsksOnceAndSavesOnce() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.connect(["claude": [], "chatgpt": [.camera], "codex": [.camera]])
        let model = fixture.model
        var saves = 0
        model.onStateChange = { _ in saves += 1 }
        var choices = AgentChoices()
        choices.set(try #require(model.findAgent("claude")), isOn: true)
        choices.set(try #require(model.findAgent("codex")), isOn: false)

        #expect(await model.shareAbility(.camera, with: choices) == .proven)
        #expect(fixture.countAsks(.camera) == 1)
        #expect(fixture.biometric.askCount == 1)
        #expect(saves == 1)
        #expect(model.state.usableDeviceAbilities == [.camera])
        #expect(listAgentsWithCamera(model) == ["chatgpt", "claude"])
        #expect(model.audit.recent(limit: 10).map(\.detail).sorted() == ["Claude: Camera", "Codex: Camera", "This phone: Camera"])
    }

    @Test func oneAgentStaysOffUntilTheOwnerChoosesIt() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.connect(["claude": []])

        #expect(await fixture.model.shareAbility(.camera, with: AgentChoices()) == .proven)
        #expect(fixture.model.state.usableDeviceAbilities == [.camera])
        #expect(listAgentsWithCamera(fixture.model).isEmpty)
    }

    @Test func startingFromAnAgentTurnsItOnAndKeepsTheOthersAsSaved() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.connect(["claude": [], "chatgpt": [.camera], "codex": []])

        #expect(await fixture.model.shareAbility(.camera, with: AgentChoices(startingAgentId: "claude")) == .proven)
        #expect(fixture.biometric.askCount == 1)
        #expect(listAgentsWithCamera(fixture.model) == ["chatgpt", "claude"])
    }

    @Test func theStartingAgentCanBeSwitchedOffAgain() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.connect(["claude": []])
        var choices = AgentChoices(startingAgentId: "claude")
        choices.set(try #require(fixture.model.findAgent("claude")), isOn: false)

        #expect(await fixture.model.shareAbility(.camera, with: choices) == .proven)
        #expect(listAgentsWithCamera(fixture.model).isEmpty)
    }

    @Test(arguments: [BiometricOutcome.cancelled, .failed])
    func aFaceCheckThatDoesNotPassSavesNothingForThePhoneOrAnyAgent(answer: BiometricOutcome) async throws {
        let fixture = try AskOnSwitchFixture(biometric: answer)
        defer { fixture.temporary.delete() }
        fixture.connect(["claude": []])
        let before = fixture.model.state

        #expect(await fixture.model.shareAbility(.camera, with: AgentChoices(startingAgentId: "claude")) == .notProven(answer))
        #expect(fixture.model.state == before)
        #expect(fixture.model.audit.recent(limit: 10).isEmpty)
    }

    @Test func aRefusalSavesNothingForAnyAgentAndIsRememberedForTheCard() async throws {
        let fixture = try AskOnSwitchFixture(afterAsk: .denied)
        defer { fixture.temporary.delete() }
        fixture.connect(["claude": []])
        let before = fixture.model.state

        #expect(await fixture.model.canStartSharing(.camera))
        #expect(await fixture.model.shareAbility(.camera, with: AgentChoices(startingAgentId: "claude")) == .refusedByIos)
        #expect(fixture.model.state == before)
        #expect(fixture.biometric.askCount == 0)
        #expect(fixture.model.refusedByIos == [.camera])
        #expect(await !fixture.model.canStartSharing(.camera))
    }

    @Test func anEarlierRefusalSkipsTheSheetWithoutAPrompt() async throws {
        let fixture = try AskOnSwitchFixture(.denied)
        defer { fixture.temporary.delete() }

        #expect(await !fixture.model.canStartSharing(.camera))
        #expect(fixture.model.refusedByIos == [.camera])
        #expect(fixture.totalAsks == 0)
    }

    @Test func aRefusalIsForgottenOnceIosAllowsIt() async throws {
        let fixture = try AskOnSwitchFixture(.granted)
        defer { fixture.temporary.delete() }
        fixture.model.refusedByIos = [.camera]

        await fixture.model.recheckRefusals()

        #expect(fixture.model.refusedByIos.isEmpty)
        #expect(fixture.totalAsks == 0)
    }

    @Test func anAgentDisconnectedWhileTheSheetWasOpenIsLeftOut() async throws {
        let fixture = try AskOnSwitchFixture()
        defer { fixture.temporary.delete() }
        fixture.connect(["claude": [], "codex": []])
        var choices = AgentChoices(startingAgentId: "claude")
        choices.set(try #require(fixture.model.findAgent("codex")), isOn: true)
        fixture.model.oauthStore.deleteConnection(id: "claude")
        fixture.save(fixture.model.state.with(agents: fixture.model.state.agents.filter { $0.key != "claude" }))

        #expect(await fixture.model.shareAbility(.camera, with: choices) == .proven)
        #expect(Set(fixture.model.state.agents.keys) == ["codex"])
        #expect(listAgentsWithCamera(fixture.model) == ["codex"])
    }

    private func listAgentsWithCamera(_ model: OwnerModel) -> [String] {
        model.state.agents.filter { $0.value.abilities.contains(.camera) }.keys.sorted()
    }
}
