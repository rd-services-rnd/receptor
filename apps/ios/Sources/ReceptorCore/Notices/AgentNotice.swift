import ReceptorProtocol

public struct AgentNotice: Sendable, Equatable {
    public static let option = "text"
    public static let maxLength = 240
    public static let agentsFooter = "An agent can post a quiet notification with its name."
    static let usage = "Use --text with one line of up to \(maxLength) characters."
    private static let namelessAgent = "Agent"

    public let title: String
    public let text: String

    public static func parse(_ call: IosCommandCall, agentName: String) throws -> AgentNotice {
        let texts = call.args.listAll(option)
        guard texts.count == 1, let text = texts.first,
              text.contains(where: { !$0.isWhitespace }),
              text.unicodeScalars.count <= maxLength,
              !text.unicodeScalars.contains(where: isUnsafe) else {
            throw UsageError(usage)
        }
        return AgentNotice(title: buildTitle(agentName: agentName), text: text)
    }

    static func buildTitle(agentName: String) -> String {
        let shown = String(String.UnicodeScalarView(agentName.unicodeScalars.filter { !isUnsafe($0) }))
        let words = shown.split(whereSeparator: \.isWhitespace)
        return words.isEmpty ? namelessAgent : "\(namelessAgent) \(words.joined(separator: " "))"
    }

    private static func isUnsafe(_ scalar: Unicode.Scalar) -> Bool {
        switch scalar.properties.generalCategory {
        case .control, .format, .lineSeparator, .paragraphSeparator: true
        default: false
        }
    }
}
