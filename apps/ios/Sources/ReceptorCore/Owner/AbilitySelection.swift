public enum AbilitySelection {
    public static func isEverythingOn(_ offered: [IosAbility], in chosen: Set<IosAbility>) -> Bool {
        !offered.isEmpty && chosen.isSuperset(of: offered)
    }

    public static func toggleAll(_ offered: [IosAbility], in chosen: Set<IosAbility>) -> Set<IosAbility> {
        isEverythingOn(offered, in: chosen) ? chosen.subtracting(offered) : chosen.union(offered)
    }
}
