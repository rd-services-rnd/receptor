import Foundation

public struct ConnectLink: Equatable, Sendable {
    public let title: String
    public let note: String?
    public let steps: ConnectSteps
    public let url: URL

    init?(title: String, note: String? = nil, steps: ConnectSteps = .none, address: String) {
        guard let url = URL(string: address) else {
            return nil
        }
        self.title = title
        self.note = note
        self.steps = steps
        self.url = url
    }

    static func buildAsk(app: String, page: String, prompt: String, placeNote: String? = nil) -> ConnectLink? {
        ConnectLink(
            title: "Ask in \(app)",
            note: [placeNote, "We’ll copy the question. If the chat opens blank, paste it and tap Send."].compactMap { $0 }.joined(separator: " "),
            address: page + PathSegment.encode(prompt)
        )
    }
}

enum ClaudeConnectors {
    private static let page = "https://claude.ai/customize/connectors"

    static var reconnectLink: ConnectLink? {
        ConnectLink(title: "Open Claude connectors", address: page)
    }

    static func buildAddLink(address: String) -> ConnectLink? {
        ConnectLink(
            title: "Open claude.ai",
            steps: ConnectSteps(
                beforeValue: ["Tap Open claude.ai. Receptor is already filled in there.", "Check that it shows this address, then tap Continue."],
                afterValue: ["Tap Confirm and add, then Connect on the next page.", ConnectSteps.matchNumber]
            ),
            address: page + "?modal=add-custom-connector&connectorName=Receptor&connectorUrl=\(PathSegment.encode(address))"
        )
    }
}
