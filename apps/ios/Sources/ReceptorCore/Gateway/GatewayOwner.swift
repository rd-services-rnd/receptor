public enum GatewayOwner: Equatable, Sendable {
    case unlinked
    case linked(GatewayAccount?)
    case invalidLabel

    public var isLinked: Bool {
        self != .unlinked
    }
}

public struct LinkedAccount: Codable, Equatable, Sendable {
    public enum Change: Sendable, Equatable {
        case refresh
        case switchIssued
        case owner(RelayPhoneId, GatewayOwner)

        public var isFromRelay: Bool {
            if case .owner = self { true } else { false }
        }
    }

    public let phoneId: String
    public let account: GatewayAccount

    public init(phoneId: String, account: GatewayAccount) {
        self.phoneId = phoneId
        self.account = account
    }

    public static func resolve(phoneId: String, stored: Self?, change: Change) -> Self? {
        let current = stored.flatMap { value in
            value.phoneId == phoneId && GatewayAccount.find(value.account.value) == value.account ? value : nil
        }
        switch change {
        case .refresh: return current
        case .switchIssued: return nil
        case .owner(let phone, let owner):
            guard phone.value == phoneId else { return current }
            switch owner {
            case .unlinked, .invalidLabel: return nil
            case .linked(nil): return current
            case .linked(let account?): return Self(phoneId: phoneId, account: account)
            }
        }
    }
}
