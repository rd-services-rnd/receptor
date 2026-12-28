import Foundation

struct OwnerShortcut: Codable, Sendable, Equatable {
    let name: String
    let agentIds: [String]

    func isShared(with connectionId: String) -> Bool {
        agentIds.contains(connectionId)
    }
}
