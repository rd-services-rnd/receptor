public enum FullAccessAsk {
    public static func isMade(for ability: IosAbility) -> Bool {
        ability == .calendar
    }

    public static func build(agentName: String, isReadOnly: Bool, deviceNoun: String) -> String {
        isReadOnly
            ? "Your \(deviceNoun) will ask for Full Access. \(agentName) can still only read."
            : "Your \(deviceNoun) will ask for Full Access. \(agentName) gets only what you allow here."
    }
}
