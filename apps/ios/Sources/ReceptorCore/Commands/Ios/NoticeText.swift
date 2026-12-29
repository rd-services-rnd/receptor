public enum NoticeText {
    private static let answerSoon = "Answer within a minute."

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
        guard leavesDevice else {
            return "\(ask) \(answerSoon)"
        }
        return "\(ask) This leaves the \(deviceNoun). \(answerSoon)"
    }

    public static func buildPermissionRequest(_ words: RequestWords, abilityNames: String) -> String {
        "Wants to use \(abilityNames): \(words.quoted)"
    }

    public static func buildFileRequest(_ words: RequestWords) -> String {
        "Wants to read a folder or file you choose: \(words.quoted)"
    }
}
