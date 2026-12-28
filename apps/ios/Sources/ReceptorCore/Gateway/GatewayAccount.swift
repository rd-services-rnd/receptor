import Foundation

public struct GatewayAccount: Equatable, Hashable, Sendable, Codable {
    public static let minLength = 3
    public static let maxLength = 254

    public let value: String

    private init(_ value: String) {
        self.value = value
    }

    public static func find(_ text: String?) -> GatewayAccount? {
        guard let text else {
            return nil
        }
        let trimmed = trimAsciiControlAndSpace(text)
        let scalars = Array(trimmed.unicodeScalars)
        guard scalars.count >= minLength && scalars.count <= maxLength else {
            return nil
        }
        guard scalars.allSatisfy({ $0.value >= 0x21 && $0.value <= 0x7e }) else {
            return nil
        }
        let atPositions = scalars.indices.filter { scalars[$0].value == 0x40 }
        guard atPositions.count == 1,
              let atIndex = atPositions.first,
              atIndex > 0,
              atIndex < scalars.count - 1 else {
            return nil
        }
        return GatewayAccount(trimmed)
    }

    private static func trimAsciiControlAndSpace(_ text: String) -> String {
        var scalars = Substring.UnicodeScalarView(text.unicodeScalars)
        while let first = scalars.first, first.value <= 0x20 {
            scalars = scalars.dropFirst()
        }
        while let last = scalars.last, last.value <= 0x20 {
            scalars = scalars.dropLast()
        }
        return String(scalars)
    }
}

public struct GatewayGrant: Equatable, Hashable, Sendable, Codable {
    public let value: String

    private init(_ value: String) {
        self.value = value
    }

    public static func find(_ text: String?) -> GatewayGrant? {
        guard let text else {
            return nil
        }
        let bytes = Array(text.utf8)
        guard let dotIndex = bytes.firstIndex(of: 0x2e) else {
            return nil
        }
        let idCount = dotIndex
        let hexCount = bytes.count - dotIndex - 1
        guard idCount >= 1 && idCount <= 128 && hexCount == 64 else {
            return nil
        }
        guard bytes[0..<dotIndex].allSatisfy(isBase64UrlByte),
              bytes[(dotIndex + 1)...].allSatisfy(GatewayRequestId.isLowercaseHexByte) else {
            return nil
        }
        return GatewayGrant(text)
    }

    static func isBase64UrlByte(_ byte: UInt8) -> Bool {
        (byte >= 0x41 && byte <= 0x5a)
            || (byte >= 0x61 && byte <= 0x7a)
            || (byte >= 0x30 && byte <= 0x39)
            || byte == 0x5f
            || byte == 0x2d
    }
}

public struct GatewayEnrolLink: Equatable, Sendable {
    public let grant: GatewayGrant
    public let account: GatewayAccount
    public let signature: Data

    public init(grant: GatewayGrant, account: GatewayAccount, signature: Data) {
        self.grant = grant
        self.account = account
        self.signature = signature
    }
}

public enum HostedHeartbeatState {
    public static let off = "off"
    public static let connecting = "connecting"
    public static let asleep = "asleep"
    public static let failed = "failed"
    public static let givenUp = "given-up"
    public static let notLinked = "not-linked"
}
