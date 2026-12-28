import Foundation
import ReceptorProtocol

public struct Principal: Codable, Equatable, Hashable, Sendable {
    public let connectionId: String
    public let clientId: String
    public let clientName: String
    public let grant: String
    public let execMode: ExecMode

    public init(
        connectionId: String,
        clientId: String,
        clientName: String,
        grant: String,
        execMode: ExecMode
    ) {
        self.connectionId = connectionId
        self.clientId = clientId
        self.clientName = clientName
        self.grant = grant
        self.execMode = execMode
    }
}
