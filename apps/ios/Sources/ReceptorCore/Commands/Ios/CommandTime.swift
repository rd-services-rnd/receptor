import Foundation

public struct CommandTime: Sendable {
    public enum Direction: Sendable {
        case past
        case future
    }

    static let nowWord = "now"
    static let readableMs = Int64(Date.distantPast.timeIntervalSince1970 * 1000)...253_402_300_799_999
    public static let msPerSecond: Int64 = 1000
    private static let unitsMs: [(suffix: String, ms: Int64)] = [
        ("ms", 1),
        ("s", 1000),
        ("m", 60_000),
        ("h", 3_600_000),
        ("d", 86_400_000),
        ("w", 604_800_000),
    ]
    private static let localPatterns = ["yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd'T'HH:mm", "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd"]
    private static let posix = Locale(identifier: "en_US_POSIX")

    public let nowMs: Int64
    public let timeZone: TimeZone

    public init(nowMs: Int64, timeZone: TimeZone) {
        self.nowMs = nowMs
        self.timeZone = timeZone
    }

    public func parse(_ text: String, option: String, direction: Direction) throws -> Int64 {
        let trimmed = text.trimmingCharacters(in: .whitespaces)
        if trimmed == Self.nowWord {
            return nowMs
        }
        if let offsetMs = Self.findDurationMs(trimmed), let ms = findShiftedMs(by: offsetMs, direction: direction) {
            return ms
        }
        if let ms = findAbsoluteMs(trimmed) {
            return ms
        }
        throw UsageError("--\(option) needs a time like 2026-10-14, 2026-10-14T09:30 or 2h, got '\(text)'")
    }

    public func format(_ ms: Int64) -> String {
        let formatter = ISO8601DateFormatter()
        formatter.timeZone = timeZone
        formatter.formatOptions = [.withInternetDateTime]
        return formatter.string(from: Self.toDate(ms))
    }

    public static func parseDurationMs(_ text: String, option: String) throws -> Int64 {
        guard let ms = findDurationMs(text.trimmingCharacters(in: .whitespaces)), ms > 0 else {
            throw UsageError("--\(option) needs a length like 10s, 500ms or 2m, got '\(text)'")
        }
        return ms
    }

    public static func toMs(_ date: Date) -> Int64 {
        findReadableMs(date) ?? (date < .distantPast ? readableMs.lowerBound : readableMs.upperBound)
    }

    public static func toDate(_ ms: Int64) -> Date {
        Date(timeIntervalSince1970: Double(ms) / 1000)
    }

    private static func findDurationMs(_ text: String) -> Int64? {
        for unit in unitsMs.sorted(by: { $0.suffix.count > $1.suffix.count }) where text.hasSuffix(unit.suffix) {
            let digits = text.dropLast(unit.suffix.count)
            guard !digits.isEmpty, digits.allSatisfy(\.isASCII), let value = Int64(digits), value >= 0 else {
                continue
            }
            let (product, overflow) = value.multipliedReportingOverflow(by: unit.ms)
            return overflow ? nil : product
        }
        return nil
    }

    private static func findReadableMs(_ date: Date) -> Int64? {
        Int64(exactly: (date.timeIntervalSince1970 * 1000).rounded()).flatMap { readableMs.contains($0) ? $0 : nil }
    }

    private func findShiftedMs(by offsetMs: Int64, direction: Direction) -> Int64? {
        let (ms, isOverflow) = direction == .past
            ? nowMs.subtractingReportingOverflow(offsetMs)
            : nowMs.addingReportingOverflow(offsetMs)
        return !isOverflow && Self.readableMs.contains(ms) ? ms : nil
    }

    private func findAbsoluteMs(_ text: String) -> Int64? {
        let zoned = ISO8601DateFormatter()
        zoned.formatOptions = [.withInternetDateTime]
        if let date = zoned.date(from: text) {
            return Self.findReadableMs(date)
        }
        let formatter = DateFormatter()
        formatter.locale = Self.posix
        formatter.timeZone = timeZone
        for pattern in Self.localPatterns {
            formatter.dateFormat = pattern
            if let date = formatter.date(from: text) {
                return Self.findReadableMs(date)
            }
        }
        return nil
    }
}
