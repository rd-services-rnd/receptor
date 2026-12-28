public struct OpenAccessAsks: VersionedFileContent {
    public static let currentVersion = 1
    public static let empty = OpenAccessAsks(askedKeys: [])

    public let askedKeys: [String]

    public init(asked: Set<IosAbility>) {
        self.init(askedKeys: asked.map(\.key).sorted())
    }

    private init(askedKeys: [String]) {
        self.askedKeys = askedKeys
    }

    public func hasAsked(_ ability: IosAbility) -> Bool {
        askedKeys.contains(ability.key)
    }

    public func findNext(
        in order: [IosAbility],
        state: OwnerState,
        isBusy: Bool,
        accesses: [IosAbility: IosAccess]
    ) -> IosAbility? {
        guard state.hasFinishedWelcome, !state.pause.isPaused, !isBusy else {
            return nil
        }
        return order.first { ability in
            state.usableDeviceAbilities.contains(ability) && accesses[ability] == .notAsked && !hasAsked(ability)
        }
    }

    public func adding(_ ability: IosAbility, verdict: IosAccessVerdict) -> OpenAccessAsks {
        guard Self.canBecomeNotAsked(ability) || verdict == .notAnswered else {
            return self
        }
        return OpenAccessAsks(askedKeys: Set(askedKeys).union([ability.key]).sorted())
    }

    public func removing(_ abilities: Set<IosAbility>) -> OpenAccessAsks {
        OpenAccessAsks(askedKeys: Set(askedKeys).subtracting(abilities.map(\.key)).sorted())
    }

    private static func canBecomeNotAsked(_ ability: IosAbility) -> Bool {
        ability == .location
    }
}
