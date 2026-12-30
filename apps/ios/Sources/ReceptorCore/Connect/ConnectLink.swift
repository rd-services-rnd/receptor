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
            note: [placeNote, "We’ll copy the question too, in case the chat opens blank."].compactMap { $0 }.joined(separator: " "),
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
                beforeValue: ["On Claude’s website, check this address, then tap Continue."],
                afterValue: ["Tap Confirm and add.", "On the next page, tap Connect.", ConnectSteps.matchNumber]
            ),
            address: page + "?modal=add-custom-connector&connectorName=Receptor&connectorUrl=\(PathSegment.encode(address))"
        )
    }
}
