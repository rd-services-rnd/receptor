public enum PermissionRequestText {
    public static let missingWhy = "Say what you need it for with --why, for example \"to see what's on this week\"."

    static let recentSteps = "For recent steps, run receptor \(IosCommand.sensorRead.name) pedometer --\(StepDays.option) \(StepDays.mostDays) instead. "
        + "It needs only \(IosAbility.motion.key)."

    public static func buildAskHint(_ ability: IosAbility) -> String {
        let ask = "To ask for it, run receptor \(IosCommand.permsRequest.name) \(ability.key) --\(IosCommand.reasonOption) \"<what you need it for>\"."
        return ability == .health ? "\(recentSteps) \(ask)" : ask
    }

    public static func buildDeclined(ownerName: String, turnedDown: [IosAbility], notAsked: [IosAbility]) -> CommandFailure {
        guard !notAsked.isEmpty else {
            return OwnerRequestRefusals.buildDeclined("\(ownerName) didn't turn that on.")
        }
        let owner = ownerName.prefix(1).uppercased() + ownerName.dropFirst()
        return Reasons.fail(
            .declined,
            "\(owner) wasn't asked about \(listKeys(notAsked)). "
                + "An earlier request, for \(listKeys(turnedDown)), was turned down, so asking for abilities is paused for up to an hour.",
            hint: "Carry on without it, and don't ask for another ability for an hour. "
                + "In Receptor, \(ownerName) can turn it on under Abilities or on this agent's page."
        )
    }

    public static func buildNotOnThisPhone(_ ability: IosAbility) -> CommandFailure {
        Reasons.fail(.unavailable, "This phone doesn't have \(ability.key).", hint: "Run receptor perms to see what it has.")
    }

    static func buildNoneNamed() -> UsageError {
        UsageError("Name an ability: \(keys).")
    }

    static func buildUnknown(_ key: String) -> UsageError {
        UsageError("There's no ability called '\(key)'. Use \(keys).")
    }

    static let tooMany = UsageError("Ask for up to \(PermissionRequest.mostAbilities) abilities at once.")

    private static let keys = listKeys(IosAbility.allCases)

    private static func listKeys(_ abilities: [IosAbility]) -> String {
        abilities.map(\.key).joined(separator: ", ")
    }
}

public struct PermissionRequestInput: Sendable, Equatable {
    public let abilities: [IosAbility]
    public let words: RequestWords

    public static func parse(_ args: ParsedArgs) throws -> PermissionRequestInput {
        var abilities: [IosAbility] = []
        for key in args.positionals {
            guard let ability = IosAbility.find(key) else {
                throw PermissionRequestText.buildUnknown(key)
            }
            if !abilities.contains(ability) {
                abilities.append(ability)
            }
        }
        guard !abilities.isEmpty else {
            throw PermissionRequestText.buildNoneNamed()
        }
        guard abilities.count <= PermissionRequest.mostAbilities else {
            throw PermissionRequestText.tooMany
        }
        let why = args.findOpt(IosCommand.reasonOption) ?? ""
        return PermissionRequestInput(
            abilities: abilities,
            words: try RequestWords.parse(why, emptyMessage: PermissionRequestText.missingWhy)
        )
    }
}
