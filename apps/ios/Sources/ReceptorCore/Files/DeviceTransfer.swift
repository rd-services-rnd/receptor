import Foundation
import ReceptorProtocol

public enum DeviceTransfer {
    public static let path = DeviceSetsConstants.transferPath
    public static let proofHeader = DeviceSetsConstants.proofHeader
    public static let sourceHeader = DeviceSetsConstants.sourceHeader
    public static let filenameHeader = DeviceSetsConstants.filenameHeader
    static let opaqueMinChars = 32
    static let opaqueMaxChars = 4096
    private static let httpsPrefix = "https://"

    public struct Proof: Sendable, Equatable, Hashable {
        public let value: String

        private init(value: String) {
            self.value = value
        }

        public static func find(_ value: String) -> Proof? {
            isOpaque(value) ? Proof(value: value) : nil
        }
    }

    public struct Link: Sendable, Equatable {
        public let url: String

        private init(url: String) {
            self.url = url
        }

        public static func find(origin: String, url: String) -> Link? {
            let prefix = origin + DeviceTransfer.path
            guard origin.hasPrefix(httpsPrefix), url.hasPrefix(prefix), isOpaque(String(url.dropFirst(prefix.count))) else {
                return nil
            }
            return Link(url: url)
        }
    }

    public struct FileInfo: Sendable, Equatable {
        public let source: DeviceSet.Handle
        public let name: String

        private init(source: DeviceSet.Handle, name: String) {
            self.source = source
            self.name = name
        }

        public static func find(source: String, encoded: String) -> FileInfo? {
            guard let device = DeviceSet.Handle.find(source), let name = decodeName(encoded), isSafeName(name) else {
                return nil
            }
            return FileInfo(source: device, name: name)
        }

        private static func decodeName(_ encoded: String) -> String? {
            let bytes = Array(encoded.utf8)
            guard !bytes.isEmpty else {
                return nil
            }
            var decoded: [UInt8] = []
            var index = 0
            while index < bytes.count {
                if bytes[index] == UInt8(ascii: "%") {
                    guard index + 2 < bytes.count,
                          let high = hexValue(bytes[index + 1]),
                          let low = hexValue(bytes[index + 2]) else {
                        return nil
                    }
                    decoded.append(high << 4 | low)
                    index += 3
                } else {
                    guard isUnreserved(bytes[index]) else {
                        return nil
                    }
                    decoded.append(bytes[index])
                    index += 1
                }
            }
            return String(decoding: decoded, as: UTF8.self)
        }

        private static func isSafeName(_ name: String) -> Bool {
            !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                && name != "."
                && name != ".."
                && !name.unicodeScalars.contains { isControl($0) || $0 == "/" || $0 == "\\" }
        }

        private static func isControl(_ scalar: Unicode.Scalar) -> Bool {
            scalar.value <= 0x1f || (0x7f...0x9f).contains(scalar.value)
        }

        private static func isUnreserved(_ byte: UInt8) -> Bool {
            isAsciiLetterOrDigit(byte) || byte == UInt8(ascii: ".") || byte == UInt8(ascii: "_")
                || byte == UInt8(ascii: "~") || byte == UInt8(ascii: "-")
        }

        private static func hexValue(_ byte: UInt8) -> UInt8? {
            switch byte {
            case UInt8(ascii: "0")...UInt8(ascii: "9"): byte - UInt8(ascii: "0")
            case UInt8(ascii: "a")...UInt8(ascii: "f"): byte - UInt8(ascii: "a") + 10
            case UInt8(ascii: "A")...UInt8(ascii: "F"): byte - UInt8(ascii: "A") + 10
            default: nil
            }
        }
    }

    private static func isOpaque(_ value: String) -> Bool {
        let bytes = Array(value.utf8)
        return (opaqueMinChars...opaqueMaxChars).contains(bytes.count)
            && bytes.allSatisfy { isAsciiLetterOrDigit($0) || $0 == UInt8(ascii: "_") || $0 == UInt8(ascii: "-") }
    }

    private static func isAsciiLetterOrDigit(_ byte: UInt8) -> Bool {
        (UInt8(ascii: "a")...UInt8(ascii: "z")).contains(byte)
            || (UInt8(ascii: "A")...UInt8(ascii: "Z")).contains(byte)
            || (UInt8(ascii: "0")...UInt8(ascii: "9")).contains(byte)
    }
}
