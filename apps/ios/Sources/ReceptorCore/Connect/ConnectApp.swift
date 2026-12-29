public enum ConnectApp: String, CaseIterable, Identifiable, Codable, Sendable {
    case claude = "claude"
    case chatGpt = "chatgpt"
    case claudeCode = "claude-code"
    case other = "other"

    public var id: Self { self }

    public var label: String {
        switch self {
        case .claude: "Claude"
        case .chatGpt: "ChatGPT"
        case .claudeCode: "Claude Code"
        case .other: "Another AI app"
        }
    }

    public var heading: String {
        self == .other ? "Add Receptor to your app" : "Add Receptor to \(label)"
    }

    public var signInHeading: String {
        self == .other ? "Sign in to connect your app" : "Sign in to connect \(label)"
    }

    public var reconnectHeading: String {
        self == .other ? "Connect your app again" : "Connect \(label) again"
    }

    public var alreadyAdded: String {
        self == .other ? "Receptor is already in my app" : "Receptor is already in \(label)"
    }

    public var waiting: String {
        self == .other ? "Waiting for sign-in" : "Waiting for \(label) to sign in"
    }

    public var planNote: String? {
        self == .chatGpt ? "Needs a ChatGPT Business, Enterprise or Edu plan." : nil
    }

    public var intro: String? {
        self == .chatGpt ? "You add Receptor on ChatGPT’s website. On a Business plan, only an admin or owner can do it." : nil
    }

    public func buildSteps(deviceNoun: String) -> ConnectSteps {
        let comeBack = "Come back to your \(deviceNoun) and match the number."
        return switch self {
        case .claude:
            ConnectSteps(
                beforeValue: [
                    "Open claude.ai/customize/connectors.",
                    "Choose Add, then Add custom connector, and paste this address:"
                ],
                afterValue: ["Choose Continue, then Add.", "Choose Connect.", comeBack]
            )
        case .chatGpt:
            ConnectSteps(
                beforeValue: [
                    "In ChatGPT on the web, open Plugins, then choose + and Add custom MCP server.",
                    "Name it, then paste this address:"
                ],
                afterValue: ["Choose OAuth, accept the warning, then choose Create as a plugin.", "Install the plugin.", comeBack]
            )
        case .claudeCode:
            ConnectSteps(beforeValue: ["Run this in a terminal:"], afterValue: [ClaudeCodeCommand.signInStep, comeBack])
        case .other:
            ConnectSteps(beforeValue: ["Open your app’s connection settings and paste this into the MCP server address field."], afterValue: [comeBack])
        }
    }

    public func buildReconnectSteps(deviceNoun: String) -> ReconnectSteps {
        switch self {
        case .claude:
            ReconnectSteps(steps: [
                "Choose your Receptor connector.",
                "If Receptor is already connected there, disconnect it, then choose Connect to link this \(deviceNoun) again."
            ])
        case .chatGpt:
            ReconnectSteps(steps: ["In ChatGPT, open your Receptor plugin and sign in again when asked."])
        case .claudeCode:
            ReconnectSteps(steps: [ClaudeCodeCommand.reconnectStep])
        case .other:
            ReconnectSteps(steps: ["Open the Receptor server in your app and sign in again."])
        }
    }

    public func buildAddLink(address: String) -> ConnectLink? {
        self == .claude ? ClaudeConnectors.buildAddLink(address: address) : nil
    }

    public var reconnectLink: ConnectLink? {
        self == .claude ? ClaudeConnectors.reconnectLink : nil
    }

    public func buildValue(address: String) -> String {
        self == .claudeCode ? ClaudeCodeCommand.buildAddServer(address: address) : address
    }

    public static func find(clientName: String) -> Self {
        switch ReplaceableAgents.KnownClient.fromClientName(clientName) {
        case .claude: .claude
        case .chatGpt: .chatGpt
        case .claudeCode: .claudeCode
        case .other: .other
        }
    }

    public func matches(_ pending: PendingAuthorization) -> Bool {
        guard pending.path == .receptorAddress else { return false }
        return self == .other || Self.find(clientName: pending.clientName) == self
    }
}
