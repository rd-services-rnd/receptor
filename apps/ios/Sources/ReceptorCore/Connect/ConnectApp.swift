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
        case .other: "An app that accepts an MCP address"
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

    public var steps: ConnectSteps {
        switch self {
        case .claude:
            ConnectSteps(
                beforeValue: [
                    "Open claude.ai/customize/connectors.",
                    "Choose Add, then Add custom connector, and paste this address:"
                ],
                afterValue: ["Choose Continue, then Add."]
            )
        case .chatGpt:
            ConnectSteps(
                beforeValue: [
                    "In ChatGPT on the web, open Plugins, then choose + and Add custom MCP server.",
                    "Name it, then paste this address:"
                ],
                afterValue: ["Choose OAuth, accept the warning, then choose Create as a plugin.", "Install the plugin."]
            )
        case .claudeCode:
            ConnectSteps(beforeValue: ["Run this in a terminal:"], afterValue: [ClaudeCodeCommand.signInStep])
        case .other:
            ConnectSteps(beforeValue: ["Paste this address into your app."], afterValue: [])
        }
    }

    public var reconnectSteps: ReconnectSteps {
        switch self {
        case .claude:
            ReconnectSteps(steps: ["Choose your Receptor connector.", "Choose Connect. If you don’t see it, choose Disconnect first."])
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
