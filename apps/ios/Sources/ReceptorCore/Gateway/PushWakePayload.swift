import Foundation

public struct PushWakeSignal: Equatable, Hashable, Sendable {
    public let wakeId: String
    public let kind: PushWakeOpenWireNames.ProvisionalWakeKind
    public let deadlineMs: Int64?

    public init(wakeId: String, kind: PushWakeOpenWireNames.ProvisionalWakeKind, deadlineMs: Int64? = nil) {
        self.wakeId = wakeId
        self.kind = kind
        self.deadlineMs = deadlineMs
    }

    public var requestId: ConnectionEvent.RequestId? {
        ConnectionEvent.RequestId(wakeId)
    }
}

public enum PushWakePayloadParser {
    private static let maxWakeIdLength = 128

    public static func find(from jsonData: Data) -> PushWakeSignal? {
        guard let root = try? JsonValue.parseData(jsonData),
              let object = root.objectValue
        else {
            return nil
        }
        guard let rawWake = object[PushWakeOpenWireNames.ProvisionalApnsPayloadField.wake]?.stringValue,
              let wakeId = parseWakeId(rawWake)
        else {
            return nil
        }
        if let rawKindValue = object[PushWakeOpenWireNames.ProvisionalApnsPayloadField.wakeKind] {
            guard let rawKind = rawKindValue.stringValue,
                  let kind = PushWakeOpenWireNames.ProvisionalWakeKind(rawValue: rawKind),
                  kind != .activity
            else {
                return nil
            }
            return PushWakeSignal(wakeId: wakeId, kind: kind)
        }
        guard let aps = object[PushWakeOpenWireNames.ProvisionalApnsPayloadField.aps]?.objectValue,
              aps[PushWakeOpenWireNames.ProvisionalApnsPayloadField.contentAvailable]?.int64Value == 1
        else {
            return nil
        }
        return PushWakeSignal(wakeId: wakeId, kind: .background)
    }

    public static func findSentAtMs(from jsonData: Data) -> Int64? {
        guard let root = try? JsonValue.parseData(jsonData),
              let sentAtMs = root.objectValue?[PushWakeOpenWireNames.ProvisionalApnsPayloadField.sentAtMs]?.int64Value,
              sentAtMs > 0
        else {
            return nil
        }
        return sentAtMs
    }

    static func parseWakeId(_ raw: String) -> String? {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        let scalars = Array(trimmed.unicodeScalars)
        guard !scalars.isEmpty && scalars.count <= maxWakeIdLength else {
            return nil
        }
        guard scalars.allSatisfy(isPrintableNonWhitespaceAscii) else {
            return nil
        }
        return trimmed
    }

    private static func isPrintableNonWhitespaceAscii(_ scalar: Unicode.Scalar) -> Bool {
        scalar.value >= 0x21 && scalar.value <= 0x7e
    }
}

public enum PushTokenKind: CaseIterable, Sendable {
    case device
    case activity

    public var path: String {
        switch self {
        case .device: PushWakeOpenWireNames.ProvisionalEndpoint.pushTokenPath
        case .activity: PushWakeOpenWireNames.ProvisionalEndpoint.activityTokenPath
        }
    }

    var bodyField: String {
        switch self {
        case .device: PushWakeOpenWireNames.ProvisionalPushTokenBodyField.apnsToken
        case .activity: PushWakeOpenWireNames.ProvisionalPushTokenBodyField.activityToken
        }
    }

    var maxHexLength: Int {
        switch self {
        case .device: 256
        case .activity: 512
        }
    }
}

public struct PushTokenRegistration: Equatable, Hashable, Sendable {
    private static let minHexLength = 64

    public let kind: PushTokenKind
    public let apnsTokenHex: String
    public let environment: PushWakeOpenWireNames.ProvisionalApnsEnvironment
    public let bundleId: String

    private init(
        kind: PushTokenKind,
        apnsTokenHex: String,
        environment: PushWakeOpenWireNames.ProvisionalApnsEnvironment,
        bundleId: String
    ) {
        self.kind = kind
        self.apnsTokenHex = apnsTokenHex
        self.environment = environment
        self.bundleId = bundleId
    }

    public static func parse(
        kind: PushTokenKind = .device,
        apnsTokenHex: String,
        environment: PushWakeOpenWireNames.ProvisionalApnsEnvironment,
        bundleId: String
    ) -> PushTokenRegistration? {
        let hexBytes = Array(apnsTokenHex.utf8)
        guard hexBytes.count >= minHexLength,
              hexBytes.count <= kind.maxHexLength,
              hexBytes.count.isMultiple(of: 2),
              hexBytes.allSatisfy(isHexByte)
        else {
            return nil
        }
        let trimmedBundleId = bundleId.trimmingCharacters(in: .whitespacesAndNewlines)
        let bundleScalars = Array(trimmedBundleId.unicodeScalars)
        guard !bundleScalars.isEmpty,
              bundleScalars.allSatisfy({ $0.value >= 0x21 && $0.value <= 0x7e })
        else {
            return nil
        }
        return PushTokenRegistration(
            kind: kind,
            apnsTokenHex: apnsTokenHex.lowercased(),
            environment: environment,
            bundleId: trimmedBundleId
        )
    }

    public func toJsonObject() -> [String: JsonValue] {
        [
            PushWakeOpenWireNames.ProvisionalPushTokenBodyField.platform: .string(
                PushWakeOpenWireNames.ProvisionalPushPlatform.ios
            ),
            kind.bodyField: .string(apnsTokenHex),
            PushWakeOpenWireNames.ProvisionalPushTokenBodyField.apnsEnv: .string(environment.rawValue),
            PushWakeOpenWireNames.ProvisionalPushTokenBodyField.bundleId: .string(bundleId),
        ]
    }

    private static func isHexByte(_ byte: UInt8) -> Bool {
        (byte >= 0x30 && byte <= 0x39)
            || (byte >= 0x41 && byte <= 0x46)
            || (byte >= 0x61 && byte <= 0x66)
    }
}
