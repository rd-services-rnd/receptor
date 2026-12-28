import Foundation

public struct StatusSnapshot: Codable, Equatable, Sendable {
    public static let staleAfterMs: Int64 = 24 * 60 * 60 * 1000
    public static let refreshAfterMs: Int64 = 60 * 60 * 1000

    public let isPaused: Bool
    public let requestExpiriesMs: [Int64]
    public let updatedAtMs: Int64

    public init(isPaused: Bool, requestExpiriesMs: [Int64], updatedAtMs: Int64) {
        self.isPaused = isPaused
        self.requestExpiriesMs = requestExpiriesMs.sorted()
        self.updatedAtMs = updatedAtMs
    }

    public static func parse(_ data: Data) throws -> StatusSnapshot {
        try JSONDecoder().decode(StatusSnapshot.self, from: data)
    }

    public func build() throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        return try encoder.encode(self)
    }

    public func shouldReplace(_ previous: StatusSnapshot?) -> Bool {
        guard let previous else {
            return true
        }
        let isSameStatus = previous.isPaused == isPaused && previous.requestExpiriesMs == requestExpiriesMs
        return !isSameStatus || updatedAtMs - previous.updatedAtMs >= Self.refreshAfterMs
    }

    public func countWaitingRequests(atMs: Int64) -> Int {
        isPaused ? 0 : requestExpiriesMs.filter { $0 > atMs }.count
    }

    public func listChangeTimesMs(afterMs: Int64, zone: TimeZone) -> [Int64] {
        let staleAtMs = updatedAtMs + Self.staleAfterMs
        let nextDay = CalendarDay.build(updatedAtMs, zone: zone).toNextDay().toStart(in: zone)
        let nextDayMs = Int64(nextDay.timeIntervalSince1970 * 1000)
        return Set(requestExpiriesMs + [nextDayMs, staleAtMs]).filter { $0 > afterMs && $0 <= staleAtMs }.sorted()
    }
}
