import Foundation
import Testing
@testable import ReceptorCore

@Suite struct ConnectAppTests {
    private static let url = "https://example.org/mcp"
    private static let matchNumber = "A Receptor page will open. When it shows a number, come back here."

    @Test func eachChoiceHasTheApprovedHeading() {
        #expect(ConnectApp.allCases.map(\.label) == ["Claude", "ChatGPT", "Claude Code", "Another AI app"])
        #expect(ConnectApp.allCases.map(\.heading) == [
            "Add Receptor to Claude", "Add Receptor to ChatGPT", "Add Receptor to Claude Code", "Add Receptor to your app",
        ])
        #expect(ConnectApp.allCases.map { $0.buildReconnectHeading(agentName: nil) } == [
            "Reconnect Claude", "Reconnect ChatGPT", "Reconnect Claude Code", "Reconnect your AI app",
        ])
        #expect(ConnectApp.other.buildReconnectHeading(agentName: "Garden helper") == "Reconnect Garden helper")
        #expect(ConnectApp.other.buildReconnectHeading(agentName: "Unnamed client") == "Reconnect your AI app")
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
        #expect(link.note == nil)
        #expect(link.steps == ConnectSteps(
            beforeValue: ["Check this address in Claude, then choose Connect. \(Self.matchNumber)"],
            afterValue: []
        ))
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
        #expect(ConnectApp.claude.buildSteps() == ConnectSteps(
            beforeValue: ["Open claude.ai/customize/connectors.", "Choose Add, then Add custom connector, and paste this address:"],
            afterValue: ["Choose Continue, then Confirm and add.", "On the next page, choose Connect.", Self.matchNumber]
        ))
    }

    @Test func claudeReconnectsFromItsConnectorsPage() throws {
        let link = try #require(ConnectApp.claude.reconnectLink)
        #expect(link.title == "Open Claude connectors")
        #expect(link.note == nil)
        #expect(link.url.absoluteString == "https://claude.ai/customize/connectors")
    }

    @Test func aQuestionOpensInTheAppsThatTakeOneInALink() throws {
        let prompt = "What’s on? A & B"
        let encoded = "What%E2%80%99s%20on%3F%20A%20%26%20B"
        #expect(ConnectApp.claude.buildAskLink(prompt: prompt)?.url.absoluteString == "https://claude.ai/new?q=" + encoded)
        #expect(ConnectApp.chatGpt.buildAskLink(prompt: prompt)?.url.absoluteString == "https://chatgpt.com/?q=" + encoded)
        #expect(ConnectApp.claude.buildAskLink(prompt: prompt)?.title == "Ask in Claude")
        let copied = "If the chat is empty, just paste. Your question is copied."
        #expect(ConnectApp.claude.buildAskLink(prompt: prompt)?.note == copied)
        #expect(ConnectApp.chatGpt.buildAskLink(prompt: prompt)?.note
            == "If Receptor is missing, use ChatGPT on the web. " + copied)
        #expect(ConnectApp.claudeCode.buildAskLink(prompt: prompt) == nil)
        #expect(ConnectApp.other.buildAskLink(prompt: prompt) == nil)
    }

    @Test(arguments: ConnectApp.allCases.filter { $0 != .claude })
    func theOtherAppsHaveNoLink(app: ConnectApp) {
        #expect(app.buildAddLink(address: Self.url) == nil)
        #expect(app.reconnectLink == nil)
    }

    @Test func chatGptAddsACustomMcpServerFromPlugins() {
        #expect(ConnectApp.chatGpt.buildSteps() == ConnectSteps(
            beforeValue: [
                "In ChatGPT on the web, open Plugins, then choose + and Add custom MCP server.",
                "Name it Receptor, then paste this address:"
            ],
            afterValue: ["Choose OAuth and check the address before continuing.", "Choose Create as a plugin, then install it.", Self.matchNumber]
        ))
    }

    @Test func onlyChatGptOpensItsWebsiteBesideTheAddressAndNeverItsApp() throws {
        let link = try #require(ConnectApp.chatGpt.siteLink)
        #expect(link.title == "Open chatgpt.com")
        #expect(link.url.absoluteString == "https://chatgpt.com/?no_universal_links=1")
        #expect(ConnectApp.allCases.filter { $0.siteLink != nil } == [.chatGpt])
    }

    @Test func chatGptSaysWhichPlanAndWhoCanAddReceptorBeforeTheSteps() {
        #expect(ConnectApp.chatGpt.planNote == "Plus, Pro, Business, Enterprise or Edu")
        #expect(ConnectApp.chatGpt.intro == "On a Business plan, only an admin or owner can add Receptor.")
        let others = ConnectApp.allCases.filter { $0 != .chatGpt }
        #expect(others.allSatisfy { $0.planNote == nil && $0.intro == nil })
    }

    @Test func claudeCodeNamesTheServerItAddsWhenItSignsIn() {
        #expect(ConnectApp.claudeCode.buildSteps() == ConnectSteps(
            beforeValue: ["Run this in a terminal:"],
            afterValue: ["Then open Claude Code, run /mcp and choose phone to sign in.", Self.matchNumber]
        ))
    }

    @Test func anotherAppAsksTheOwnerToPasteTheAddress() {
        #expect(ConnectApp.other.buildSteps() == ConnectSteps(
            beforeValue: ["Open your app’s connection settings and paste this into the MCP server address field."],
            afterValue: [Self.matchNumber]
        ))
    }

    @Test func everyWayToAddReceptorEndsByMatchingTheNumber() {
        for app in ConnectApp.allCases {
            #expect(app.buildSteps().afterValue.last == Self.matchNumber)
        }
        #expect(ConnectApp.claude.buildReconnectSteps(deviceNoun: "iPad", agentName: nil).note?.contains("add this iPad in Agents") == true)
    }

    @Test func onlyAnAppReceptorCanFindByItsAddressHasAgentsToOpen() {
        let links = ConnectApp.allCases.map { $0.buildAgentsLink(gatewayBase: "https://gw.example.org")?.url.absoluteString }
        #expect(links == ["https://gw.example.org/agents", "https://gw.example.org/agents", nil, nil])
        #expect(ConnectApp.allCases.map(\.host) == ["claude.ai", "chatgpt.com", nil, nil])
    }

    @Test func everyAppSaysHowToSignInAgainWithTheServerItAlreadyHas() {
        #expect(ConnectApp.claude.buildReconnectSteps(deviceNoun: "phone", agentName: nil) == ReconnectSteps(
            steps: ["Choose your Receptor connector, then Connect.", Self.matchNumber],
            note: "If Claude still works with another phone, add this phone in Agents instead. Nothing needs disconnecting."
        ))
        #expect(ConnectApp.chatGpt.buildReconnectSteps(deviceNoun: "phone", agentName: nil) == ReconnectSteps(
            steps: ["In ChatGPT, open your Receptor plugin and sign in again when asked."],
            note: "If ChatGPT still works with another phone, add this phone in Agents instead. Nothing needs disconnecting."
        ))
        #expect(ConnectApp.claudeCode.buildReconnectSteps(deviceNoun: "phone", agentName: nil) == ReconnectSteps(
            steps: ["In Claude Code, run /mcp and choose phone to sign in again."]
        ))
        #expect(ConnectApp.other.buildReconnectSteps(deviceNoun: "phone", agentName: nil) == ReconnectSteps(
            steps: ["In your AI app, open connection settings, choose Receptor and sign in again."]
        ))
        #expect(ConnectApp.other.buildReconnectSteps(deviceNoun: "phone", agentName: "Garden helper") == ReconnectSteps(
            steps: ["In Garden helper, open connection settings, choose Receptor and sign in again."]
        ))
    }

    @Test func theWayBackToTheFirstStepsSaysWhenToTakeIt() {
        #expect(ConnectApp.allCases.map(\.notListedLabel) == [
            "Receptor isn’t listed", "Receptor isn’t listed", "Add Receptor to Claude Code", "Receptor isn’t listed",
        ])
    }

    @Test func theNotificationsPageNamesTheChosenApp() {
        #expect(ConnectApp.claude.noticesLine == "Receptor will tell you when Claude is connected and when it needs your OK.")
        #expect(ConnectApp.other.noticesLine == "Receptor will tell you when your AI app is connected and when it needs your OK.")
    }

    @Test func whereToFinishIsAlwaysSaid() {
        let line = "Finish in your browser, then come back to Receptor."
        #expect(ConnectApp.allCases.map { $0.buildFinishLine(isOnComputer: false, agentName: nil) } == [
            line, line, "Go back to Claude Code to finish.", "Go back to your AI app to finish.",
        ])
        #expect(ConnectApp.allCases.map { $0.buildFinishLine(isOnComputer: false, agentName: "Garden helper") } == [
            line, line, "Go back to Claude Code to finish.", "Go back to Garden helper to finish.",
        ])
        #expect(ConnectApp.other.buildFinishLine(isOnComputer: false, agentName: "Unnamed client") == "Go back to your AI app to finish.")
        #expect(Set(ConnectApp.allCases.map { $0.buildFinishLine(isOnComputer: true, agentName: "Garden helper") }) == ["Finish on your computer"])
    }
}
