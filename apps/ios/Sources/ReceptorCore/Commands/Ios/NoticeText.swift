public enum NoticeText {
    public static func buildRequest(
        _ command: IosCommand,
        change: ChangePreview?,
        deviceNoun: String
    ) -> String {
        buildRequest(
            attempt: CommandText.buildAttempt(command, change: change),
            leavesDevice: command.leavesDevice,
            deviceNoun: deviceNoun
        )
    }

    public static func buildRequest(attempt: String, leavesDevice: Bool, deviceNoun: String) -> String {
        let ask = "Wants to \(attempt)."
        return leavesDevice ? "\(ask) This leaves the \(deviceNoun)." : ask
    }

    public static func buildAccessTitle(agentName: String) -> String {
        "\(RequestText.toVisibleLine(agentName)) is asking for access"
    }

    public static func buildConnectedTitle(agentName: String) -> String {
        "\(RequestText.toVisibleLine(agentName)) is connected"
    }

    public static let connectedLine = "Tap to ask your first question."
    public static let accessLine = "Open Receptor to review it."
}
