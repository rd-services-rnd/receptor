#if DEBUG
import Foundation
import ReceptorCore

enum RelayStubEndpoint {
    private struct Fields: Decodable {
        let signInBase: String
        let control: String
        let key: String
    }

    static func find(folder: StorageFolder) -> RelayEndpoint? {
        let url = folder.fileUrl(.relayStub)
        guard FileManager.default.fileExists(atPath: url.path(percentEncoded: false)) else {
            return nil
        }
        do {
            let fields = try JSONDecoder().decode(Fields.self, from: Data(contentsOf: url))
            AppLog.record(.relayStubInUse)
            return RelayEndpoint(gatewayBase: fields.signInBase, control: fields.control, key: RelayNarrowKey.parse(fields.key))
        } catch {
            AppLog.record(.relayStubUnreadable)
            return nil
        }
    }
}
#endif
