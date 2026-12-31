import Foundation
import ReceptorCore

struct AddressContext: Codable, Equatable {
    enum Destination: Codable, Equatable {
        case connect
        case settings
    }

    let destination: Destination
    let verifier: String
    var account: GatewayAccount?

    func agreesToSharing(once signIn: GatewaySignIn) -> Bool {
        guard case .granted = signIn else { return false }
        return destination == .connect && matches(signIn)
    }

    func matches(_ signIn: GatewaySignIn) -> Bool {
        switch signIn {
        case .none: false
        case .started(let started): verifier == started.verifier
        case .confirming(let confirming): verifier == confirming.verifier
        case .granted(let granted): verifier == granted.verifier
        }
    }
}

extension KeychainStore {
    func findAddressValue<Value: Decodable>(_ key: KeychainKey, as type: Value.Type) -> Value? {
        do {
            guard let data = try find(key) else { return nil }
            return try JSONDecoder().decode(type, from: data)
        } catch {
            AppLog.record(.keychainReadFailed)
            return nil
        }
    }

    func saveAddressValue<Value: Encodable>(_ value: Value?, for key: KeychainKey) {
        do {
            if let value {
                try save(JSONEncoder().encode(value), for: key)
            } else {
                try delete(key)
            }
        } catch {
            AppLog.record(.keychainWriteFailed)
        }
    }
}
