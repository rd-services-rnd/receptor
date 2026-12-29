import Foundation
import Testing
@testable import ReceptorCore

@Suite struct ConnectAppTests {
    private static let url = "https://example.org/mcp"

    @Test func eachChoiceHasTheApprovedHeading() {
        #expect(ConnectApp.allCases.map(\.label) == ["Claude", "ChatGPT", "Claude Code", "An app that accepts an MCP address"])
        #expect(ConnectApp.allCases.map(\.heading) == [
            "Add Receptor to Claude", "Add Receptor to ChatGPT", "Add Receptor to Claude Code", "Add Receptor to your app",
        ])
        #expect(ConnectApp.allCases.map(\.reconnectHeading) == [
            "Connect Claude again", "Connect ChatGPT again", "Connect Claude Code again", "Connect your app again",
        ])
        #expect(ConnectApp.other.alreadyAdded == "Receptor is already in my app")
        #expect(ConnectApp.other.waiting == "Waiting for sign-in")
        #expect(ConnectApp.allCases.map(\.signInHeading) == [
            "Sign in to connect Claude", "Sign in to connect ChatGPT", "Sign in to connect Claude Code", "Sign in to connect your app",
        ])
    }

    @Test func theChoiceIsStoredUnderTheSameWordsAsBefore() {
        #expect(ConnectApp.allCases.map(\.rawValue) == ["claude", "chatgpt", "claude-code", "other"])
    }

    @Test func claudeCodeCopiesTheCommandAndTheOthersCopyTheAddress() {
        #expect(ConnectApp.allCases.map { $0.buildValue(address: Self.url) } == [
            Self.url, Self.url, "claude mcp add --transport http phone --scope user https://example.org/mcp", Self.url
        ])
    }

    @Test func claudeAddsACustomConnectorWithTheAddressFilledIn() throws {
        let link = try #require(ConnectApp.claude.buildAddLink(address: Self.url))
        #expect(link.title == "Open claude.ai")
        #expect(link.note == "Claude’s website opens with the details filled in. Claude calls this a connector.")
        #expect(link.steps == ["Check the address, then tap Continue and Add.", "Tap Connect.", "Come back here with the number you see."])
        #expect(link.url.absoluteString == "https://claude.ai/customize/connectors?modal=add-custom-connector"
            + "&connectorName=Receptor&connectorUrl=https%3A%2F%2Fexample.org%2Fmcp")
    }

    @Test(arguments: ["https://example.org/p/a-b_c/mcp", "https://example.org/mcp?a=1&connectorName=Other#top", "https://example.org/a b%2F+/é"])
    func claudeReadsBackExactlyTheAddress(address: String) throws {
        let link = try #require(ConnectApp.claude.buildAddLink(address: address))
        let items = try #require(URLComponents(url: link.url, resolvingAgainstBaseURL: false)?.queryItems)
        #expect(items == [
            URLQueryItem(name: "modal", value: "add-custom-connector"),
            URLQueryItem(name: "connectorName", value: "Receptor"),
            URLQueryItem(name: "connectorUrl", value: address),
        ])
        #expect(link.url.fragment() == nil)
    }

    @Test func claudeAlsoHasStepsForAComputer() {
        #expect(ConnectApp.claude.steps == ConnectSteps(
            beforeValue: ["Open claude.ai/customize/connectors.", "Choose Add, then Add custom connector, and paste this address:"],
            afterValue: ["Choose Continue, then Add."]
        ))
    }

    @Test func claudeReconnectsFromItsConnectorsPage() throws {
        let link = try #require(ConnectApp.claude.reconnectLink)
        #expect(link.title == "Open Claude connectors")
        #expect(link.note == nil)
        #expect(link.url.absoluteString == "https://claude.ai/customize/connectors")
    }

    @Test(arguments: ConnectApp.allCases.filter { $0 != .claude })
    func theOtherAppsHaveNoLink(app: ConnectApp) {
        #expect(app.buildAddLink(address: Self.url) == nil)
        #expect(app.reconnectLink == nil)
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
            steps: ["Choose your Receptor connector.", "Choose Connect. If you don’t see it, choose Disconnect first."]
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
