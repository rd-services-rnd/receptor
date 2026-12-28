import Foundation
import ReceptorCore

struct KeychainSignInStore: Sendable {
    private let keychain: KeychainStore

    init(keychain: KeychainStore = KeychainStore()) {
        self.keychain = keychain
    }

    func find() -> GatewaySignIn {
        let data: Data?
        do {
            data = try keychain.find(.gatewaySignIn)
        } catch {
            AppLog.record(.keychainReadFailed)
            return .none
        }
        guard let data else {
            return .none
        }
        return GatewaySignIn.parseStored(String(decoding: data, as: UTF8.self), recordFailure: AppLog.failureRecorder)
    }

    func save(_ signIn: GatewaySignIn) {
        let stored = signIn.toStored()
        do {
            if stored.isEmpty {
                try keychain.delete(.gatewaySignIn)
            } else {
                try keychain.save(Data(stored.utf8), for: .gatewaySignIn)
            }
        } catch {
            AppLog.record(.keychainWriteFailed)
        }
    }
}
