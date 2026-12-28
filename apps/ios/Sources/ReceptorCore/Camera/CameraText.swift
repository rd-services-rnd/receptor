public enum CameraText {
    public static let agentsFooter = "Receptor asks before every photo."

    public static func buildAttempt(_ lens: CameraLens) -> String {
        "take a photo with the \(lens.label)"
    }

    public static func buildInUse(agentName: String, lens: CameraLens) -> String {
        "\(agentName) is using the \(lens.label)"
    }

    public static func buildCountdown(secondsLeft: Int) -> String {
        "Taking a photo in \(secondsLeft)…"
    }
}
