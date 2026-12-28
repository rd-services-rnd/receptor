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
        self == .other ? "Add an MCP address" : "Add to \(label)"
    }

    public var waiting: String {
        self == .other ? "Waiting for sign-in" : "Waiting for \(label) to sign in"
    }

    public var steps: ConnectSteps {
        switch self {
        case .claude:
            ConnectSteps(
                beforeValue: ["In Claude, open Settings, then Connectors, then Add custom connector.", "Paste this address:"],
                afterValue: ["Choose Connect."]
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
            ReconnectSteps(
                steps: ["In Claude, open Settings, then Connectors.", "Choose your Receptor connector, then Reconnect."],
                note: "On mobile, if you don’t see Reconnect, open claude.ai in a browser."
            )
        case .chatGpt:
            ReconnectSteps(steps: ["In ChatGPT, open your Receptor plugin and sign in again when asked."])
        case .claudeCode:
            ReconnectSteps(steps: [ClaudeCodeCommand.reconnectStep])
        case .other:
            ReconnectSteps(steps: ["Open the Receptor server in your app and sign in again."])
        }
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
