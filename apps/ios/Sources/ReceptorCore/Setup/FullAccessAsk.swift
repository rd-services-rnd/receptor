public enum FullAccessAsk {
    public static func isMade(for ability: IosAbility) -> Bool {
        ability == .calendar
    }

    public static func build(agentName: String, isReadOnly: Bool, deviceNoun: String) -> String {
        let ask = "Your \(deviceNoun) will ask for Full Access for Receptor."
        return isReadOnly
            ? "\(ask) \(agentName) stays on Read only and can’t change your events."
            : "\(ask) \(agentName) gets only the access you allow in Receptor."
    }
}
