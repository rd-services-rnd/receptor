import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

@Suite("Owner remote narrowing plans") struct OwnerRemotePlansTests {
    private static let names = ["abc123": "Claude", "def456": "Codex"]

    private static func buildState(pause: OwnerPause = .on, isAgentPaused: Bool = false) -> OwnerState {
        let claude = AgentAccess.buildAtSignIn(mode: .careful, abilities: [])
            .with(pause: isAgentPaused ? .paused(atMs: 5) : .on)
        let codex = AgentAccess.buildAtSignIn(mode: .careful, abilities: [])
        return OwnerState(
            hasFinishedWelcome: true,
            pause: pause,
            deviceAbilities: [],
            agents: ["abc123": claude, "def456": codex]
        )
    }

    private static func ref(_ value: String) throws -> ConnectionRef {
        try ConnectionRef.parse(value)
    }

    @Test("A remote pause pauses everything and records where it came from")
    func pause() {
        let change = Self.buildState().planRemoteNarrowing(.pause, agentNames: Self.names, atMs: 42)
        #expect(change.after.pause == .paused(atMs: 42))
        #expect(change.notes == [OwnerAuditNote(action: .remotePause, detail: "your dashboard")])
        #expect(!change.needsBiometric)
    }

    @Test("Pausing a paused phone changes nothing and records nothing")
    func pauseAlreadyPaused() {
        let state = Self.buildState(pause: .paused(atMs: 1))
        #expect(state.planRemoteNarrowing(.pause, agentNames: Self.names, atMs: 42) == .none(state))
    }

    @Test("A remote agent pause pauses that agent only")
    func pauseAgent() throws {
        let change = Self.buildState().planRemoteNarrowing(.pauseAgent(try Self.ref("abc123")), agentNames: Self.names, atMs: 42)
        #expect(change.after.findAgent("abc123")?.pause == .paused(atMs: 42))
        #expect(change.after.findAgent("def456")?.pause == .on)
        #expect(change.after.pause == .on)
        #expect(change.notes == [OwnerAuditNote(action: .remotePauseAgent, detail: "Claude")])
    }

    @Test("Pausing a paused agent changes nothing and records nothing")
    func pauseAgentAlreadyPaused() throws {
        let state = Self.buildState(isAgentPaused: true)
        let change = state.planRemoteNarrowing(.pauseAgent(try Self.ref("abc123")), agentNames: Self.names, atMs: 42)
        #expect(change == .none(state))
    }

    @Test("A remote revoke removes that connection")
    func revoke() throws {
        let change = Self.buildState().planRemoteNarrowing(.revokeConnection(try Self.ref("abc123")), agentNames: Self.names, atMs: 42)
        #expect(change.after.agents.keys.sorted() == ["def456"])
        #expect(change.listRemovedConnectionIds() == ["abc123"])
        #expect(change.notes == [OwnerAuditNote(action: .remoteRevoke, detail: "Claude (abc123)")])
    }

    @Test("Disconnect all removes every connection and is recorded")
    func disconnectAll() {
        let change = Self.buildState().planRemoteNarrowing(.disconnectAll, agentNames: Self.names, atMs: 42)
        #expect(change.after.agents.isEmpty)
        #expect(change.listRemovedConnectionIds() == ["abc123", "def456"])
        #expect(change.notes == [OwnerAuditNote(action: .remoteDisconnectAll, detail: "")])
    }

    @Test("An unknown connection changes nothing and records no such connection", arguments: [
        NarrowingKind.pauseAgent, NarrowingKind.revoke,
    ])
    func unknownConnection(kind: NarrowingKind) throws {
        let state = Self.buildState()
        let narrowing = try RemoteNarrowing.parse(kind: kind.rawValue, ref: "zzz999")
        let change = state.planRemoteNarrowing(narrowing, agentNames: Self.names, atMs: 42)
        #expect(change.after == state)
        #expect(change.notes == [
            OwnerAuditNote(action: narrowing.auditAction, detail: "zzz999", outcome: "no such connection"),
        ])
    }

    @Test("No narrowing ever widens access", arguments: [
        RemoteNarrowing.pause, .disconnectAll,
    ])
    func neverWidens(narrowing: RemoteNarrowing) throws {
        let narrowings = [narrowing, .pauseAgent(try Self.ref("abc123")), .revokeConnection(try Self.ref("def456"))]
        let states = [Self.buildState(), Self.buildState(pause: .paused(atMs: 1)), Self.buildState(isAgentPaused: true)]
        for state in states {
            for each in narrowings {
                let after = state.planRemoteNarrowing(each, agentNames: Self.names, atMs: 42).after
                #expect(!(state.pause.isPaused && !after.pause.isPaused))
                #expect(after.deviceAbilities == state.deviceAbilities)
                #expect(Set(after.agents.keys).isSubset(of: Set(state.agents.keys)))
                for (id, agent) in after.agents {
                    let before = try #require(state.findAgent(id))
                    #expect(agent.record == before.record)
                    #expect(agent.abilities == before.abilities)
                    #expect(!(before.pause.isPaused && !agent.pause.isPaused))
                }
            }
        }
    }
}
