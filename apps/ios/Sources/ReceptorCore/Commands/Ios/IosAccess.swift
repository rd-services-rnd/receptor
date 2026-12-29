import Foundation

public enum IosAccess: String, Sendable, Equatable, CaseIterable {
    case notAsked = "not_asked"
    case denied = "denied"
    case restricted = "restricted"
    case limited = "limited"
    case granted = "granted"
    case asked = "asked"
    case writeOnly = "write_only"
    case notOnDevice = "not_on_device"

    public var key: String {
        rawValue
    }

    public var canRead: Bool {
        self == .granted || self == .limited || self == .asked
    }

    public var canChange: Bool {
        self == .granted
    }

    public static func listRefused(
        among shared: [IosAbility],
        findAccess: (IosAbility) -> IosAccess?
    ) -> [IosAbility] {
        shared.filter { $0 != .health && findAccess($0) == .denied }
    }

    public func settle(isAllowed: Bool?) -> IosAccess {
        guard self == .notAsked, let isAllowed else {
            return self
        }
        return isAllowed ? .granted : .denied
    }

    public func buildFailure(_ ability: IosAbility, ownerName: String) -> CommandFailure {
        let settingsHint = "\(ownerName) can allow it in the Settings app, under Apps, Receptor."
        return switch self {
        case .notOnDevice:
            Reasons.fail(.unavailable, "This phone has no \(ability.label).")
        case .notAsked:
            Reasons.fail(
                .unavailable,
                "iOS hasn't asked about \(ability.label) yet.",
                hint: PermissionRequestText.buildAskHint(ability)
            )
        case .writeOnly:
            Reasons.fail(.unavailable, "iOS lets Receptor add to \(ability.label) but not read it.", hint: settingsHint)
        case .restricted:
            Reasons.fail(.unavailable, "iOS restricts \(ability.label) on this phone.", hint: "Screen Time or a device profile sets this.")
        case .limited:
            Reasons.fail(
                .unavailable,
                "iOS shares only some \(ability.label) with Receptor. Changes need full access.",
                hint: settingsHint
            )
        case .denied:
            Reasons.fail(
                .unavailable,
                "iOS hasn't given Receptor access to \(ability.label).",
                hint: PermissionRequestText.buildAskHint(ability)
            )
        case .granted, .asked:
            Reasons.fail(.unavailable, "iOS hasn't given Receptor access to \(ability.label).", hint: settingsHint)
        }
    }
}
