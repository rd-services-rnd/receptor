import Foundation
import Security

enum KeychainKey: String, CaseIterable, Sendable {
    case ageDecision = "age_decision_v1"
    case hostedEnrolment = "hosted_enrolment"
    case gatewaySignIn = "gateway_sign_in"
    case addressContext = "address_context"
    case linkedAccount = "linked_account"
}

struct KeychainError: Error, Equatable, Sendable {
    let status: OSStatus
}

struct KeychainStore: Sendable {
    let service: String

    init(service: String = StorageNames.keychainService) {
        self.service = service
    }

    func save(_ data: Data, for key: KeychainKey) throws {
        let changes: [String: Any] = [
            kSecValueData as String: data,
            kSecAttrAccessible as String: StorageNames.keychainAccessibility,
        ]
        let updateStatus = SecItemUpdate(buildQuery(key) as CFDictionary, changes as CFDictionary)
        if updateStatus == errSecSuccess {
            return
        }
        guard updateStatus == errSecItemNotFound else {
            throw KeychainError(status: updateStatus)
        }
        let addition = buildQuery(key).merging(changes) { _, new in new }
        let addStatus = SecItemAdd(addition as CFDictionary, nil)
        guard addStatus == errSecSuccess else {
            throw KeychainError(status: addStatus)
        }
    }

    func find(_ key: KeychainKey) throws -> Data? {
        var query = buildQuery(key)
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        if status == errSecItemNotFound {
            return nil
        }
        guard status == errSecSuccess else {
            throw KeychainError(status: status)
        }
        return result as? Data
    }

    func delete(_ key: KeychainKey) throws {
        let status = SecItemDelete(buildQuery(key) as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else {
            throw KeychainError(status: status)
        }
    }

    private func buildQuery(_ key: KeychainKey) -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key.rawValue,
            kSecUseDataProtectionKeychain as String: true,
        ]
    }
}
