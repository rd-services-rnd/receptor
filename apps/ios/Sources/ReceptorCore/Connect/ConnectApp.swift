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

    public func buildSteps() -> ConnectSteps {
        switch self {
        case .claude:
            ConnectSteps(
                beforeValue: [
                    "Open claude.ai/customize/connectors.",
                    "Choose Add, then Add custom connector, and paste this address:"
                ],
                afterValue: ["Choose Continue, then Add.", "Choose Connect.", ConnectSteps.matchNumber]
            )
        case .chatGpt:
            ConnectSteps(
                beforeValue: [
                    "In ChatGPT on the web, open Plugins, then choose + and Add custom MCP server.",
                    "Name it Receptor, then paste this address:"
                ],
                afterValue: ["Choose OAuth and check the address before continuing.", "Choose Create as a plugin, then install it.", ConnectSteps.matchNumber]
            )
        case .claudeCode:
            ConnectSteps(beforeValue: ["Run this in a terminal:"], afterValue: [ClaudeCodeCommand.signInStep, ConnectSteps.matchNumber])
        case .other:
            ConnectSteps(beforeValue: ["Open your app’s connection settings and paste this into the MCP server address field."], afterValue: [ConnectSteps.matchNumber])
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

    public var siteLink: ConnectLink? {
        self == .chatGpt ? ConnectLink(title: "Open chatgpt.com", address: "https://chatgpt.com/?no_universal_links=1") : nil
    }

    public func buildAskLink(prompt: String) -> ConnectLink? {
        switch self {
        case .claude: ConnectLink.buildAsk(app: label, page: "https://claude.ai/new?q=", prompt: prompt)
        case .chatGpt:
            ConnectLink.buildAsk(
                app: label,
                page: "https://chatgpt.com/?q=",
                prompt: prompt,
                placeNote: "Ask in ChatGPT, on its website if the app doesn’t offer Receptor."
            )
        case .claudeCode, .other: nil
        }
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
