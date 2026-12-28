import Foundation

public struct Ids: Sendable {
    public static let shortLength = 6
    public static let shortAlphabet = "abcdefghijkmnpqrstuvwxyz23456789"

    private static let shortAlphabetBytes = Array(shortAlphabet.utf8)

    private let fillBytes: @Sendable (Int) -> Data
    private let nextInt: @Sendable (Int) -> Int

    public init(
        fillBytes: @escaping @Sendable (Int) -> Data,
        nextInt: @escaping @Sendable (Int) -> Int
    ) {
        self.fillBytes = fillBytes
        self.nextInt = nextInt
    }

    public func token(bytes: Int = 32) -> String {
        guard bytes > 0 else {
            return ""
        }
        return P256Primitives.encodeBase64Url(fillBytes(bytes))
    }

    public func below(_ bound: Int) -> Int {
        nextInt(bound)
    }

    public func short(length: Int = Self.shortLength) -> String {
        guard length > 0 else {
            return ""
        }
        var out: [UInt8] = []
        out.reserveCapacity(length)
        for _ in 0..<length {
            let index = nextInt(Self.shortAlphabetBytes.count)
            out.append(Self.shortAlphabetBytes[index])
        }
        return String(decoding: out, as: UTF8.self)
    }

    public static func isShort(_ value: String) -> Bool {
        value.count == shortLength && value.allSatisfy { shortAlphabet.contains($0) }
    }
}

public enum SystemIds {
    public static let shared = build()

    public static func build() -> Ids {
        Ids(
            fillBytes: { count in
                guard count > 0 else {
                    return Data()
                }
                var rng = SystemRandomNumberGenerator()
                var bytes = [UInt8](repeating: 0, count: count)
                for index in bytes.indices {
                    bytes[index] = UInt8.random(in: 0...255, using: &rng)
                }
                return Data(bytes)
            },
            nextInt: { bound in
                precondition(bound > 0)
                var rng = SystemRandomNumberGenerator()
                return Int.random(in: 0..<bound, using: &rng)
            }
        )
    }
}
