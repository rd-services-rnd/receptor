import Foundation
import ReceptorCore

struct RelayEndpoint: Sendable {
    static let gatewayAddress = "https://mcp.receptor.sh"
    static let controlHost = "api.receptorrelay.com"

    let gatewayBase: String
    let control: String
    let key: RelayNarrowKey

    static var shipped: RelayEndpoint {
        RelayEndpoint(gatewayBase: gatewayAddress, control: controlHost, key: .shipped)
    }

    static func find(folder: StorageFolder) -> RelayEndpoint {
        #if DEBUG
        if let stub = RelayStubEndpoint.find(folder: folder) {
            return stub
        }
        #endif
        return shipped
    }
}
