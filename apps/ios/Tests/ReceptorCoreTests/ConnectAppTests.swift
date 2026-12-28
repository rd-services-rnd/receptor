import Foundation
import Testing
@testable import ReceptorCore

@Suite struct ConnectAppTests {
    private static let url = "https://example.org/mcp"

    @Test func eachChoiceHasTheApprovedHeading() {
        #expect(ConnectApp.allCases.map(\.label) == ["Claude", "ChatGPT", "Claude Code", "An app that accepts an MCP address"])
        #expect(ConnectApp.allCases.map(\.heading) == ["Add to Claude", "Add to ChatGPT", "Add to Claude Code", "Add an MCP address"])
        #expect(ConnectApp.other.waiting == "Waiting for sign-in")
    }

    @Test func theChoiceIsStoredUnderTheSameWordsAsBefore() {
        #expect(ConnectApp.allCases.map(\.rawValue) == ["claude", "chatgpt", "claude-code", "other"])
    }

    @Test func claudeCodeCopiesTheCommandAndTheOthersCopyTheAddress() {
        #expect(ConnectApp.allCases.map { $0.buildValue(address: Self.url) } == [
            Self.url, Self.url, "claude mcp add --transport http phone --scope user https://example.org/mcp", Self.url
        ])
    }

    @Test func claudeAddsACustomConnectorFromSettings() {
        #expect(ConnectApp.claude.steps == ConnectSteps(
            beforeValue: ["In Claude, open Settings, then Connectors, then Add custom connector.", "Paste this address:"],
            afterValue: ["Choose Connect."]
        ))
    }

    @Test func chatGptAddsACustomMcpServerFromPlugins() {
        #expect(ConnectApp.chatGpt.steps == ConnectSteps(
            beforeValue: [
                "In ChatGPT on the web, open Plugins, then choose + and Add custom MCP server.",
                "Name it, then paste this address:"
            ],
            afterValue: ["Choose OAuth, accept the warning, then choose Create as a plugin.", "Install the plugin."]
        ))
    }

    @Test func claudeCodeNamesTheServerItAddsWhenItSignsIn() {
        #expect(ConnectApp.claudeCode.steps == ConnectSteps(
            beforeValue: ["Run this in a terminal:"],
            afterValue: ["Then open Claude Code, run /mcp and choose phone to sign in."]
        ))
    }

    @Test func anotherAppAsksTheOwnerToPasteTheAddress() {
        #expect(ConnectApp.other.steps == ConnectSteps(beforeValue: ["Paste this address into your app."], afterValue: []))
    }

    @Test func everyAppSaysHowToSignInAgainWithTheServerItAlreadyHas() {
        #expect(ConnectApp.claude.reconnectSteps == ReconnectSteps(
            steps: ["In Claude, open Settings, then Connectors.", "Choose your Receptor connector, then Reconnect."],
            note: "On mobile, if you don’t see Reconnect, open claude.ai in a browser."
        ))
        #expect(ConnectApp.chatGpt.reconnectSteps == ReconnectSteps(
            steps: ["In ChatGPT, open your Receptor plugin and sign in again when asked."]
        ))
        #expect(ConnectApp.claudeCode.reconnectSteps == ReconnectSteps(
            steps: ["In Claude Code, run /mcp and choose phone to sign in again."]
        ))
        #expect(ConnectApp.other.reconnectSteps == ReconnectSteps(
            steps: ["Open the Receptor server in your app and sign in again."]
        ))
    }
}
