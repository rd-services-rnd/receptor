import Foundation
import ReceptorProtocol

public enum PolicyError: Error, Sendable, Equatable {
    case codeInternetMismatch(code: CodeAccess, internet: InternetAccess)
}

public struct AgentSettings: Codable, Sendable, Equatable, Hashable {
    public let asksEveryStep: Bool
    public let canAct: Bool
    public let canUseAnyApp: Bool
    public let asking: Set<Outbound>
    public let asksAfterReading: Bool
    public let messagingApps: MessagingAsking
    public let code: CodeAccess
    public let internet: InternetAccess
    public let usesRiskyAbilities: Bool

    public init(
        asksEveryStep: Bool,
        canAct: Bool,
        canUseAnyApp: Bool,
        asking: Set<Outbound>,
        asksAfterReading: Bool,
        messagingApps: MessagingAsking,
        code: CodeAccess,
        internet: InternetAccess,
        usesRiskyAbilities: Bool
    ) throws {
        guard Self.matchesCodeAndInternet(code, internet) else {
            throw PolicyError.codeInternetMismatch(code: code, internet: internet)
        }
        self.asksEveryStep = asksEveryStep
        self.canAct = canAct
        self.canUseAnyApp = canUseAnyApp
        self.asking = asking
        self.asksAfterReading = asksAfterReading
        self.messagingApps = messagingApps
        self.code = code
        self.internet = internet
        self.usesRiskyAbilities = usesRiskyAbilities
    }

    internal init(
        uncheckedAsksEveryStep asksEveryStep: Bool,
        canAct: Bool,
        canUseAnyApp: Bool,
        asking: Set<Outbound>,
        asksAfterReading: Bool,
        messagingApps: MessagingAsking,
        code: CodeAccess,
        internet: InternetAccess,
        usesRiskyAbilities: Bool
    ) {
        precondition(Self.matchesCodeAndInternet(code, internet))
        self.asksEveryStep = asksEveryStep
        self.canAct = canAct
        self.canUseAnyApp = canUseAnyApp
        self.asking = asking
        self.asksAfterReading = asksAfterReading
        self.messagingApps = messagingApps
        self.code = code
        self.internet = internet
        self.usesRiskyAbilities = usesRiskyAbilities
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        try self.init(
            asksEveryStep: try container.decode(Bool.self, forKey: .asksEveryStep),
            canAct: try container.decode(Bool.self, forKey: .canAct),
            canUseAnyApp: try container.decode(Bool.self, forKey: .canUseAnyApp),
            asking: try container.decode(Set<Outbound>.self, forKey: .asking),
            asksAfterReading: try container.decode(Bool.self, forKey: .asksAfterReading),
            messagingApps: try container.decode(MessagingAsking.self, forKey: .messagingApps),
            code: try container.decode(CodeAccess.self, forKey: .code),
            internet: try container.decode(InternetAccess.self, forKey: .internet),
            usesRiskyAbilities: try container.decode(Bool.self, forKey: .usesRiskyAbilities)
        )
    }

    public var sendsUnasked: Set<Outbound> {
        if asksEveryStep || !canAct {
            return []
        }
        return Set(Outbound.allCases).subtracting(asking)
    }

    public func asks(_ kind: Outbound) -> Bool {
        asking.contains(kind)
    }

    public func isNarrowerOrEqual(to other: AgentSettings) -> Bool {
        (asksEveryStep || !other.asksEveryStep)
            && (!canAct || other.canAct)
            && (!canUseAnyApp || other.canUseAnyApp)
            && asking.isSuperset(of: other.asking)
            && (asksAfterReading || !other.asksAfterReading)
            && messagingApps.isNarrowerOrEqual(to: other.messagingApps)
            && code.isNarrowerOrEqual(to: other.code)
            && internet.isNarrowerOrEqual(to: other.internet)
            && (!usesRiskyAbilities || other.usesRiskyAbilities)
    }

    public func isWiderSomewhere(than before: AgentSettings) -> Bool {
        !isNarrowerOrEqual(to: before)
    }

    public func toNoWider(than other: AgentSettings) -> AgentSettings {
        AgentSettings(
            uncheckedAsksEveryStep: asksEveryStep || other.asksEveryStep,
            canAct: canAct && other.canAct,
            canUseAnyApp: canUseAnyApp && other.canUseAnyApp,
            asking: asking.union(other.asking),
            asksAfterReading: asksAfterReading || other.asksAfterReading,
            messagingApps: MessagingAsking.narrowest(messagingApps, other.messagingApps),
            code: CodeAccess.narrowest(code, other.code),
            internet: InternetAccess.narrowest(internet, other.internet),
            usesRiskyAbilities: usesRiskyAbilities && other.usesRiskyAbilities
        )
    }

    public func with(
        asksEveryStep: Bool? = nil,
        canAct: Bool? = nil,
        canUseAnyApp: Bool? = nil,
        asking: Set<Outbound>? = nil,
        asksAfterReading: Bool? = nil,
        messagingApps: MessagingAsking? = nil,
        code: CodeAccess? = nil,
        internet: InternetAccess? = nil,
        usesRiskyAbilities: Bool? = nil
    ) throws -> AgentSettings {
        try AgentSettings(
            asksEveryStep: asksEveryStep ?? self.asksEveryStep,
            canAct: canAct ?? self.canAct,
            canUseAnyApp: canUseAnyApp ?? self.canUseAnyApp,
            asking: asking ?? self.asking,
            asksAfterReading: asksAfterReading ?? self.asksAfterReading,
            messagingApps: messagingApps ?? self.messagingApps,
            code: code ?? self.code,
            internet: internet ?? self.internet,
            usesRiskyAbilities: usesRiskyAbilities ?? self.usesRiskyAbilities
        )
    }

    internal func updating(
        asksEveryStep: Bool? = nil,
        canAct: Bool? = nil,
        canUseAnyApp: Bool? = nil,
        asking: Set<Outbound>? = nil,
        asksAfterReading: Bool? = nil,
        messagingApps: MessagingAsking? = nil,
        code: CodeAccess? = nil,
        internet: InternetAccess? = nil,
        usesRiskyAbilities: Bool? = nil
    ) -> AgentSettings {
        AgentSettings(
            uncheckedAsksEveryStep: asksEveryStep ?? self.asksEveryStep,
            canAct: canAct ?? self.canAct,
            canUseAnyApp: canUseAnyApp ?? self.canUseAnyApp,
            asking: asking ?? self.asking,
            asksAfterReading: asksAfterReading ?? self.asksAfterReading,
            messagingApps: messagingApps ?? self.messagingApps,
            code: code ?? self.code,
            internet: internet ?? self.internet,
            usesRiskyAbilities: usesRiskyAbilities ?? self.usesRiskyAbilities
        )
    }

    public static func matchesCodeAndInternet(_ code: CodeAccess, _ internet: InternetAccess) -> Bool {
        switch code {
        case .none:
            internet == .off
        case .offline:
            internet == .off || internet == .allowedSites
        case .online:
            internet == .anySite
        }
    }
}
