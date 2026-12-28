import Foundation
import ReceptorProtocol

public struct PhoneSocketHeaders: Equatable, Sendable {
    public static let appVersionHeader = RelayControlConstants.phoneSocketHeaders[0]
    public static let deviceNameHeader = RelayControlConstants.phoneSocketHeaders[1]
    public static let platformHeader = PushWakeOpenWireNames.ProvisionalSocketHeader.platform
    public static let platform = PushWakeOpenWireNames.ProvisionalPushPlatform.ios
    public static let deviceNameMaxChars = 64

    public let appVersion: String?
    public let deviceName: String?

    public init(appVersion: String?, deviceName: String?) {
        self.appVersion = appVersion
        self.deviceName = deviceName
    }

    public func toPairs() -> [(String, String)] {
        var pairs: [(String, String)] = []
        if let appVersion {
            pairs.append((Self.appVersionHeader, appVersion))
        }
        if let deviceName {
            pairs.append((Self.deviceNameHeader, deviceName))
        }
        pairs.append((DeviceSetsConstants.approvalHeader, DeviceSetsConstants.approvalVersion))
        pairs.append((DeviceSet.supportHeader, DeviceSet.version))
        pairs.append((Self.platformHeader, Self.platform))
        return pairs
    }

    public static func of(appVersion: String?, deviceName: String?) -> PhoneSocketHeaders {
        PhoneSocketHeaders(
            appVersion: appVersion.flatMap { isValidVersion($0) ? $0 : nil },
            deviceName: deviceName.flatMap(toHeaderName)
        )
    }

    private static func isValidVersion(_ version: String) -> Bool {
        let bytes = Array(version.utf8)
        guard bytes.count >= 1 && bytes.count <= 32 else {
            return false
        }
        guard isAsciiAlphaNumeric(bytes[0]) else {
            return false
        }
        return bytes.dropFirst().allSatisfy { byte in
            isAsciiAlphaNumeric(byte) || byte == 0x2e || byte == 0x2b || byte == 0x2d
        }
    }

    private static func isAsciiAlphaNumeric(_ byte: UInt8) -> Bool {
        (byte >= 0x30 && byte <= 0x39)
            || (byte >= 0x41 && byte <= 0x5a)
            || (byte >= 0x61 && byte <= 0x7a)
    }

    private static func toHeaderName(_ name: String) -> String? {
        var collapsed = ""
        var previousWasSpace = true
        for scalar in name.unicodeScalars {
            if scalar.properties.isWhitespace {
                if !previousWasSpace {
                    collapsed.append(" ")
                    previousWasSpace = true
                }
            } else if scalar.value >= 0x20 && scalar.value <= 0x7e {
                if scalar.value == 0x20 {
                    if !previousWasSpace {
                        collapsed.append(" ")
                        previousWasSpace = true
                    }
                } else {
                    collapsed.unicodeScalars.append(scalar)
                    previousWasSpace = false
                }
            }
        }
        let trimmed = collapsed.trimmingCharacters(in: CharacterSet(charactersIn: " "))
        let truncated = String(trimmed.prefix(deviceNameMaxChars))
            .trimmingCharacters(in: CharacterSet(charactersIn: " "))
        return truncated.isEmpty ? nil : truncated
    }
}
