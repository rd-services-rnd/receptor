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

    public var host: String? {
        switch self {
        case .claude: "claude.ai"
        case .chatGpt: "chatgpt.com"
        case .claudeCode, .other: nil
        }
    }

    public var heading: String {
        self == .other ? "Add Receptor to your app" : "Add Receptor to \(label)"
    }

    public var signInHeading: String {
        self == .other ? "Sign in to connect your app" : "Sign in to connect \(label)"
    }

    private var nameInSentence: String {
        self == .other ? "your AI app" : label
    }

    private func buildName(_ agentName: String?) -> String {
        agentName.flatMap { $0 == ClientName.unnamed ? nil : $0 } ?? nameInSentence
    }

    public func buildReconnectHeading(agentName: String?) -> String {
        "Reconnect \(buildName(agentName))"
    }

    public var notListedLabel: String {
        self == .claudeCode ? heading : "Receptor isn’t listed"
    }

    public var noticesLine: String {
        "Receptor will tell you when \(nameInSentence) is connected and when it needs your OK."
    }

    public func buildFinishLine(isOnComputer: Bool, agentName: String?) -> String {
        guard !isOnComputer else { return ConnectSteps.finishOnComputer }
        guard host == nil else { return ConnectSteps.finishInBrowser }
        return "Go back to \(self == .other ? buildName(agentName) : label) to finish."
    }

    public var planNote: String? {
        self == .chatGpt ? "Plus, Pro, Business, Enterprise or Edu" : nil
    }

    public var intro: String? {
        self == .chatGpt ? "On a Business plan, only an admin or owner can add Receptor." : nil
    }

    public func buildSteps() -> ConnectSteps {
        switch self {
        case .claude:
            ConnectSteps(
                beforeValue: [
                    "Open claude.ai/customize/connectors.",
                    "Choose Add, then Add custom connector, and paste this address:"
                ],
                afterValue: ["Choose Continue, then Confirm and add.", "On the next page, choose Connect.", ConnectSteps.matchNumber]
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

    public func buildReconnectSteps(deviceNoun: String, agentName: String?) -> ReconnectSteps {
        switch self {
        case .claude:
            ReconnectSteps(
                steps: ["Choose your Receptor connector, then Connect.", ConnectSteps.matchNumber],
                note: Self.buildAgentsNote(app: label, deviceNoun: deviceNoun)
            )
        case .chatGpt:
            ReconnectSteps(
                steps: ["In ChatGPT, open your Receptor plugin and sign in again when asked."],
                note: Self.buildAgentsNote(app: label, deviceNoun: deviceNoun)
            )
        case .claudeCode:
            ReconnectSteps(steps: [ClaudeCodeCommand.reconnectStep])
        case .other:
            ReconnectSteps(steps: [
                "In \(buildName(agentName)), open connection settings, choose Receptor and sign in again."
            ])
        }
    }

    private static func buildAgentsNote(app: String, deviceNoun: String) -> String {
        "If \(app) still works with another phone, add this \(deviceNoun) in Agents instead. Nothing needs disconnecting."
    }

    public func buildAgentsLink(gatewayBase: String) -> ConnectLink? {
        host.flatMap { _ in ConnectLink(title: "Open Agents", address: "\(gatewayBase)/agents") }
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
                placeNote: "If Receptor is missing, use ChatGPT on the web."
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
