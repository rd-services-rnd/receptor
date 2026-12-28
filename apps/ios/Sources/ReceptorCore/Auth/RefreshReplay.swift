#if canImport(CryptoKit)
import CryptoKit
#else
import Crypto
#endif
import Foundation

public struct RefreshReplay: Codable, Sendable, Equatable, Hashable {
    public struct Reply: Sendable, Equatable, Hashable {
        public let accessToken: String
        public let refreshToken: String

        public init(accessToken: String, refreshToken: String) {
            self.accessToken = accessToken
            self.refreshToken = refreshToken
        }
    }

    public let successorAccessHash: String
    public let successorRefreshHash: String
    public let sealedReply: String

    private static let keyPurpose = "receptor refresh replay"
    private static let separator = "\n"
    private static let tagBytes = 16
    private static let oneMessagePerKeyNonce = Data(count: 12)

    public init(successorAccessHash: String, successorRefreshHash: String, sealedReply: String) {
        self.successorAccessHash = successorAccessHash
        self.successorRefreshHash = successorRefreshHash
        self.sealedReply = sealedReply
    }

    public func open(usedRefreshToken: String) -> Reply? {
        guard let raw = Data(base64Encoded: sealedReply), raw.count >= Self.tagBytes else {
            return nil
        }
        let key = Self.deriveKey(usedRefreshToken: usedRefreshToken)
        let ciphertext = raw.dropLast(Self.tagBytes)
        let tag = raw.suffix(Self.tagBytes)
        guard let plain = decryptUnauthenticatedOrNil(ciphertext: ciphertext, tag: tag, key: key),
              let text = String(data: plain, encoding: .utf8) else {
            return nil
        }
        let parts = text.split(separator: "\n", omittingEmptySubsequences: false)
        guard parts.count == 2 else {
            return nil
        }
        return Reply(accessToken: String(parts[0]), refreshToken: String(parts[1]))
    }

    public static func seal(
        usedRefreshToken: String,
        successorAccessHash: String,
        successorRefreshHash: String,
        reply: Reply
    ) throws -> RefreshReplay {
        let plain = Data((reply.accessToken + separator + reply.refreshToken).utf8)
        let key = deriveKey(usedRefreshToken: usedRefreshToken)
        let nonce = try AES.GCM.Nonce(data: oneMessagePerKeyNonce)
        let sealedBox = try AES.GCM.seal(plain, using: key, nonce: nonce)
        let combined = sealedBox.ciphertext + sealedBox.tag
        return RefreshReplay(
            successorAccessHash: successorAccessHash,
            successorRefreshHash: successorRefreshHash,
            sealedReply: combined.base64EncodedString()
        )
    }

    private static func deriveKey(usedRefreshToken: String) -> SymmetricKey {
        let macKey = SymmetricKey(data: Data(usedRefreshToken.utf8))
        let derived = HMAC<SHA256>.authenticationCode(for: Data(keyPurpose.utf8), using: macKey)
        return SymmetricKey(data: Data(derived))
    }

    private func decryptUnauthenticatedOrNil(ciphertext: Data, tag: Data, key: SymmetricKey) -> Data? {
        do {
            let nonce = try AES.GCM.Nonce(data: Self.oneMessagePerKeyNonce)
            let box = try AES.GCM.SealedBox(nonce: nonce, ciphertext: ciphertext, tag: tag)
            return try AES.GCM.open(box, using: key)
        } catch {
            return nil
        }
    }
}
