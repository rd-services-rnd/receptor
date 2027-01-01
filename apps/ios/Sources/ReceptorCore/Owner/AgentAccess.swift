import Foundation
import ReceptorProtocol

public struct AgentAccess: Codable, Sendable, Equatable, Hashable {
    public let record: AgentRecord
    public let abilities: Set<IosAbility>
    public let pause: OwnerPause

    public init(record: AgentRecord, abilities: Set<IosAbility>, pause: OwnerPause = .on) {
        self.record = record
        self.abilities = abilities
        self.pause = pause
    }

    public func with(
        record: AgentRecord? = nil,
        abilities: Set<IosAbility>? = nil,
        pause: OwnerPause? = nil
    ) -> AgentAccess {
        AgentAccess(
            record: record ?? self.record,
            abilities: abilities ?? self.abilities,
            pause: pause ?? self.pause
        )
    }

    public static func buildAtSignIn(mode: AgentMode, abilities: Set<IosAbility>) -> AgentAccess {
        AgentAccess(record: .build(mode), abilities: abilities)
    }
}
