import Foundation

public struct ConnectLink: Equatable, Sendable {
    public let title: String
    public let note: String?
    public let url: URL

    init?(title: String, note: String? = nil, address: String) {
        guard let url = URL(string: address) else {
            return nil
        }
        self.title = title
        self.note = note
        self.url = url
    }
}

enum ClaudeConnectors {
    private static let page = "https://claude.ai/customize/connectors"

    static var reconnectLink: ConnectLink? {
        ConnectLink(title: "Open Claude connectors", address: page)
    }

    static func buildAddLink(address: String) -> ConnectLink? {
        ConnectLink(
            title: "Add custom connector",
            note: "Claude asks you to check the address first.",
            address: page + "?modal=add-custom-connector&connectorName=Receptor&connectorUrl=\(PathSegment.encode(address))"
        )
    }
}
