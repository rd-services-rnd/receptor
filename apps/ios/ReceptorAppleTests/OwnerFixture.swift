import Foundation
import ReceptorCore
import ReceptorProtocol
@testable import Receptor

enum OwnerFixture {
    static func buildState(
        pause: OwnerPause = .on,
        device: Set<IosAbility> = Set(IosAbility.allCases),
        agent: Set<IosAbility> = Set(IosAbility.allCases),
        agentPause: OwnerPause = .on,
        mode: AgentMode = .careful,
        canAskToChange: Bool = false,
        healthConsent: HealthConsent? = HealthConsent(atMs: 1),
        agentIds: [String] = ["c1"]
    ) -> OwnerState {
        OwnerState(
            hasFinishedWelcome: true,
            pause: pause,
            deviceAbilities: device,
            agents: Dictionary(uniqueKeysWithValues: agentIds.map {
                ($0, AgentAccess(record: .build(mode), abilities: agent, canAskToChange: canAskToChange, pause: agentPause))
            }),
            healthConsent: healthConsent
        )
    }

    static func buildContext(connectionId: String = "c1") -> ToolContext {
        let principal = Principal(
            connectionId: connectionId,
            clientId: "client",
            clientName: "Claude",
            grant: "g",
            execMode: .receptor
        )
        return ToolContext(principal: principal, clientName: "Claude", progress: { _ in })
    }

    static func buildConnection(id: String = "c1", name: String = "Claude on the laptop") -> Connection {
        Connection(id: id, clientId: "client", clientName: "Claude", redirectUri: "http://localhost/cb", grant: "g", createdAt: 1, lastUsedAt: 2, name: name)
    }
}
