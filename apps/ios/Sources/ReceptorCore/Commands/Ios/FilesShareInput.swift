import Foundation

public enum FilesShareSource: Sendable, Equatable {
    case photo(id: String)
    case file(path: String)

    public static let photosPrefix = "photos/"

    public static func find(_ text: String) -> FilesShareSource {
        let path = text.trimmingCharacters(in: .whitespaces)
        let photoId = path.dropFirst(photosPrefix.count)
        guard path.hasPrefix(photosPrefix), !photoId.isEmpty else {
            return .file(path: path)
        }
        return .photo(id: String(photoId))
    }

    public var ability: IosAbility {
        switch self {
        case .photo: .photos
        case .file: .files
        }
    }
}

public struct FilesShareInput: Sendable, Equatable {
    public static let ttlOption = "ttl"
    public static let deviceOption = "device"
    public static let onceOption = "once"
    public static let defaultTtlMs: Int64 = 3_600_000
    public static let maxTtlMs: Int64 = 7 * 24 * 3_600_000
    public static let longTtlMessage = "--ttl can be at most 7d"
    public static let oneDeviceMessage = "Choose one device."
    public static let unknownDeviceMessage = "Choose a device from receptor devices."

    public let source: FilesShareSource
    public let terms: FileLinkTerms
    public let device: DeviceSet.Handle?

    public static func parse(_ call: IosCommandCall) throws -> FilesShareInput {
        let source = FilesShareSource.find(try call.args.getPositional(at: 0, label: "<path>"))
        let ttlMs = try parseTtlMs(call.args)
        let device = try parseDevice(call.args)
        return FilesShareInput(
            source: source,
            terms: FileLinkTerms(ttlMs: ttlMs, isOnce: call.args.hasFlag(onceOption), isForOneDevice: device != nil),
            device: device
        )
    }

    static func parseTtlMs(_ args: ParsedArgs) throws -> Int64 {
        let ttlMs = try args.findOpt(ttlOption).map(ShareDuration.parseMs) ?? defaultTtlMs
        guard ttlMs <= maxTtlMs else {
            throw UsageError(longTtlMessage)
        }
        return ttlMs
    }

    private static func parseDevice(_ args: ParsedArgs) throws -> DeviceSet.Handle? {
        guard let value = args.findOpt(deviceOption) else {
            return nil
        }
        guard args.listAll(deviceOption).count == 1 else {
            throw UsageError(oneDeviceMessage)
        }
        guard let device = DeviceSet.Handle.find(value) else {
            throw UsageError(unknownDeviceMessage)
        }
        return device
    }
}

enum ShareDuration {
    static let tooLongMessage = "Duration is too long"
    private static let secondUnit: Character = "s"
    private static let unitsMs: [Character: Int64] = ["s": 1000, "m": 60_000, "h": 3_600_000, "d": 86_400_000]

    static func parseMs(_ text: String) throws -> Int64 {
        let trimmed = text.trimmingCharacters(in: .whitespaces).lowercased()
        let digits = trimmed.prefix { $0.isASCII && $0.isNumber }
        let suffix = trimmed.dropFirst(digits.count)
        guard !digits.isEmpty, suffix.count <= 1, let unitMs = unitsMs[suffix.first ?? secondUnit] else {
            throw UsageError("'\(text)' isn't a duration like 30m, 2h or 7d")
        }
        guard let count = Int64(digits), count <= Int64.max / unitMs else {
            throw UsageError(tooLongMessage)
        }
        return count * unitMs
    }
}
