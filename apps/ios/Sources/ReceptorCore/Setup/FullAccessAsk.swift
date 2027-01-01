public enum FullAccessAsk {
    public static func isMade(for ability: IosAbility) -> Bool {
        ability == .calendar
    }

    public static func build(agentName: String, isReadOnly: Bool) -> String {
        isReadOnly
            ? "Choose Full Access so \(agentName) can read it. Changes stay off."
            : "Choose Full Access. \(agentName) gets only what you allow here."
    }
}
