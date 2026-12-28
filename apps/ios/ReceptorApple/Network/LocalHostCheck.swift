import Foundation
import ReceptorCore

enum LocalAdmission: Sendable, Equatable {
    case admitted(base: String)
    case unknownHost
    case originRefused
}

struct LocalHostCheck: Sendable {
    let list: HostAllowList

    static func build(port: Int, addresses: [String]) -> LocalHostCheck {
        LocalHostCheck(list: HostAllowList.build(port: port, tailnetAddress: nil, tailnetName: nil, localAddresses: addresses))
    }

    func admit(peerAddress: String, host: String?, origin: String?) -> LocalAdmission {
        guard let host else {
            return .unknownHost
        }
        let input = HttpOriginInput.parse(peerAddress: peerAddress, requestHost: host)
        guard case .admitted(let base, _) = list.admit(input) else {
            return .unknownHost
        }
        if let origin, !list.isOriginAllowed(origin) {
            return .originRefused
        }
        return .admitted(base: base)
    }
}
