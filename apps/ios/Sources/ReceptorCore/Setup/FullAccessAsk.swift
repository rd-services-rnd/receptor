public enum FullAccessAsk {
    public static func isMade(for ability: IosAbility) -> Bool {
        ability == .calendar
    }

    public static func build(agentName: String, isReadOnly: Bool, deviceNoun: String) -> String {
        isReadOnly
            ? "Your \(deviceNoun) will ask for Full Access. \(agentName) still can’t change your events."
            : "Your \(deviceNoun) will ask for Full Access. \(agentName) gets only what you allow here."
    }
}
