import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

@Suite("IosCommandGate") struct IosCommandGateTests {
    private static let everyAbility = Set(IosAbility.allCases)

    @Test("Each mode decides each tier", arguments: [
        (AgentMode.readOnly, CommandTier.metadata, IosGateDecision.run),
        (.readOnly, .read, .run),
        (.readOnly, .act, .refuse(.readOnly)),
        (.readOnly, .outbound, .refuse(.readOnly)),
        (.askMeFirst, .metadata, .run),
        (.askMeFirst, .read, .ask(.everyStep)),
        (.askMeFirst, .act, .ask(.everyStep)),
        (.askMeFirst, .outbound, .ask(.everyStep)),
        (.careful, .metadata, .run),
        (.careful, .read, .run),
        (.careful, .act, .run),
        (.careful, .outbound, .ask(.outbound)),
        (.trusted, .read, .run),
        (.trusted, .act, .run),
        (.trusted, .outbound, .ask(.outbound)),
        (.autopilot, .act, .run),
        (.autopilot, .outbound, .ask(.outbound)),
        (.fullAccess, .metadata, .run),
        (.fullAccess, .outbound, .ask(.outbound)),
    ])
    func modeByTier(mode: AgentMode, tier: CommandTier, expected: IosGateDecision) {
        #expect(IosCommandGate.decideByMode(tier: tier, settings: mode.settings) == expected)
    }

    @Test("Checks run in order: pause, phone ability, agent ability, then mode", arguments: [
        GateCase(["contacts", "search", "Sam"], pausedEverywhere: true, agentPaused: true, .refuse(.pausedEverywhere)),
        GateCase(["contacts", "search", "Sam"], agentPaused: true, .refuse(.agentPaused)),
        GateCase(["contacts", "search", "Sam"], .refuse(.deviceAbilityOff(.contacts))),
        GateCase(["contacts", "search", "Sam"], device: [.contacts], .refuse(.agentAbilityOff(.contacts))),
        GateCase(["contacts", "search", "Sam"], device: [.contacts], agent: [.contacts], .run),
        GateCase(["shortcuts", "run", "Home"], device: [.shortcuts], agent: [.shortcuts], .refuse(.readOnly)),
        GateCase(["photos", "save", "out/image"], device: [.photos], agent: [.photos], .refuse(.readOnly)),
        GateCase(["shortcuts", "run", "Home"], device: [.shortcuts], .refuse(.agentAbilityOff(.shortcuts))),
        GateCase(["files", "share", "files/a"], device: [.photos, .files], agent: [.photos], .refuse(.agentAbilityOff(.files))),
        GateCase(["files", "share", "photos/AB"], device: [.photos, .files], agent: [.files], .refuse(.agentAbilityOff(.photos))),
        GateCase(["files", "share", "files/a"], device: [.files], agent: [.files], .refuse(.readOnly)),
        GateCase(["files", "revoke", "all"], .run),
        GateCase(["files", "request", "my invoices"], .refuse(.deviceAbilityOff(.files))),
        GateCase(["files", "request", "my invoices"], device: [.files], agent: [.files], .run),
        GateCase(["status"], pausedEverywhere: true, agentPaused: true, .run),
        GateCase(["perms"], pausedEverywhere: true, .refuse(.pausedEverywhere)),
        GateCase(["audit", "verify"], .run),
        GateCase(["sensor", "read", "steps"], device: [.photos], agent: [.motion], .refuse(.deviceAbilityOff(.motion))),
    ])
    func order(gateCase: GateCase) throws {
        let decision = IosCommandGate.decide(
            call: try IosCommandCall.parse(argv: gateCase.argv),
            agent: AgentRecord.build(.readOnly),
            isPausedEverywhere: gateCase.isPausedEverywhere,
            isAgentPaused: gateCase.isAgentPaused,
            deviceAbilities: gateCase.deviceAbilities,
            agentAbilities: gateCase.agentAbilities,
            canAskToChange: true
        )
        #expect(decision == gateCase.expected)
    }

    @Test("Sharing a file asks in every mode that can act", arguments: AgentMode.allCases.filter { $0 != .readOnly })
    func sharingAlwaysAsks(mode: AgentMode) throws {
        let decision = IosCommandGate.decide(
            call: try IosCommandCall.parse(argv: ["files", "share", "files/a"]),
            agent: AgentRecord.build(mode),
            isPausedEverywhere: false,
            isAgentPaused: false,
            deviceAbilities: Self.everyAbility,
            agentAbilities: Self.everyAbility,
            canAskToChange: false
        )
        guard case .ask = decision else {
            Issue.record("\(mode) ran without asking")
            return
        }
    }

    @Test("A custom agent that cannot act is refused like Read only")
    func customCannotAct() throws {
        let settings = try AgentMode.trusted.settings.with(canAct: false)
        let decision = IosCommandGate.decide(
            call: try IosCommandCall.parse(argv: ["shortcuts", "run", "Home"]),
            agent: AgentRecord(choice: .custom, settings: settings),
            isPausedEverywhere: false,
            isAgentPaused: false,
            deviceAbilities: Self.everyAbility,
            agentAbilities: Self.everyAbility,
            canAskToChange: true
        )
        #expect(decision == .refuse(.readOnly))
    }

    private static let changeCommands = IosCommand.allCases.filter { $0.changeKind != nil }

    private func decide(_ command: IosCommand, mode: AgentMode, canAskToChange: Bool) throws -> IosGateDecision {
        IosCommandGate.decide(
            call: try IosCommandCall.parse(argv: command.words + command.arguments.map { _ in "x" }),
            agent: AgentRecord.build(mode),
            isPausedEverywhere: false,
            isAgentPaused: false,
            deviceAbilities: Self.everyAbility,
            agentAbilities: Self.everyAbility,
            canAskToChange: canAskToChange
        )
    }

    @Test("Every change asks in every mode that can act, and Read only refuses", arguments: changeCommands)
    func changesAlwaysAsk(command: IosCommand) throws {
        for mode in AgentMode.allCases {
            let expected: IosGateDecision = switch mode {
            case .readOnly: .refuse(.readOnly)
            case .askMeFirst: .ask(.everyStep)
            default: .ask(.outbound)
            }
            #expect(try decide(command, mode: mode, canAskToChange: true) == expected, "\(mode)")
        }
    }

    @Test("An agent that was only given reading can't ask for a change", arguments: changeCommands)
    func changesOffRefuses(command: IosCommand) throws {
        let ability = try #require(command.ability)
        #expect(try decide(command, mode: .fullAccess, canAskToChange: false) == .refuse(.changesOff(ability)))
        #expect(try decide(command, mode: .readOnly, canAskToChange: false) == .refuse(.readOnly))
    }

    @Test("Reading and other asking commands don't need the change choice", arguments: [
        (IosCommand.contactsGet, IosGateDecision.run), (.photosSave, .ask(.outbound)), (.shortcutsRun, .ask(.outbound)),
    ])
    func otherCommandsIgnoreTheChangeChoice(command: IosCommand, expected: IosGateDecision) throws {
        #expect(try decide(command, mode: .careful, canAskToChange: false) == expected)
    }

    @Test("Refusals map to their reason and exit code", arguments: [
        (IosGateRefusal.pausedEverywhere, RefusalReason.paused, ExitCode.unavailable),
        (.agentPaused, .paused, .unavailable),
        (.deviceAbilityOff(.photos), .abilityOff, .denied),
        (.agentAbilityOff(.photos), .abilityOff, .denied),
        (.readOnly, .readOnly, .denied),
        (.changesOff(.contacts), .abilityOff, .denied),
    ])
    func refusalCodes(refusal: IosGateRefusal, reason: RefusalReason, exitCode: ExitCode) {
        #expect(refusal.reason == reason)
        #expect(refusal.exitCode == exitCode)
        let failure = refusal.buildFailure(ownerName: "Alex", clientName: "Claude")
        #expect(failure.refusal == reason)
        #expect(failure.exitCode == exitCode)
    }

    @Test("Refusal text follows the Android wording")
    func refusalText() {
        let readOnly = IosGateRefusal.readOnly.buildFailure(ownerName: "Alex", clientName: "Claude")
        #expect(ToolRefusalText.build(readOnly)
            == "receptor: read-only: This agent is set to Read only.\nhint: Alex can change it in Receptor, on Claude's page.\n")
        let paused = IosGateRefusal.agentPaused.buildFailure(ownerName: "Alex", clientName: "Claude")
        #expect(paused.message == "Alex paused Claude on the phone.")
        let device = IosGateRefusal.deviceAbilityOff(.calendar).buildFailure(ownerName: "Alex", clientName: "Claude")
        #expect(device.message == "Alex hasn't shared Calendar on this phone.")
        let changes = IosGateRefusal.changesOff(.calendar).buildFailure(ownerName: "Alex", clientName: "Claude")
        #expect(changes.message == "Claude may read Calendar but not ask to change it.")
    }
}

struct GateCase: Sendable, CustomTestStringConvertible {
    let argv: [String]
    let isPausedEverywhere: Bool
    let isAgentPaused: Bool
    let deviceAbilities: Set<IosAbility>
    let agentAbilities: Set<IosAbility>
    let expected: IosGateDecision

    init(
        _ argv: [String],
        pausedEverywhere: Bool = false,
        agentPaused: Bool = false,
        device: Set<IosAbility> = [],
        agent: Set<IosAbility> = [],
        _ expected: IosGateDecision
    ) {
        self.argv = argv
        self.isPausedEverywhere = pausedEverywhere
        self.isAgentPaused = agentPaused
        self.deviceAbilities = device
        self.agentAbilities = agent
        self.expected = expected
    }

    var testDescription: String {
        argv.joined(separator: " ")
    }
}
