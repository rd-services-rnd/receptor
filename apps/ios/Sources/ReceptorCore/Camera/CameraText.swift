public enum CameraText {
    public static let agentsFooter = "Receptor asks before each camera session."
    public static let request = "It can take photos with either camera until you tap Done."
    public static let attempt = "use your camera"

    public static func buildInUse(agentName: String) -> String {
        "\(agentName) is using your camera"
    }

    public static func buildCount(_ count: Int) -> String {
        switch count {
        case 0: ""
        case 1: "1 photo taken"
        default: "\(count) photos taken"
        }
    }

    public static func buildCountdown(secondsLeft: Int) -> String {
        "Taking a photo in \(secondsLeft)…"
    }
}
