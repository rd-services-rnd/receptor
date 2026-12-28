import Foundation

enum HealthSpans {
    static func merge(_ ranges: [HealthRange]) -> [HealthRange] {
        var merged: [HealthRange] = []
        for range in ranges.sorted(by: { $0.startMs < $1.startMs }) {
            guard let last = merged.last, range.startMs < last.endMs else {
                merged.append(range)
                continue
            }
            merged[merged.count - 1] = HealthRange(startMs: last.startMs, endMs: max(last.endMs, range.endMs))
        }
        return merged
    }

    static func sumMs(_ merged: [HealthRange], within range: HealthRange) -> Int64 {
        merged.reduce(0) { $0 + countSharedMs($1, range) }
    }

    private static func countSharedMs(_ range: HealthRange, _ other: HealthRange) -> Int64 {
        max(0, min(range.endMs, other.endMs) - max(range.startMs, other.startMs))
    }
}

extension CalendarDay {
    func toRange(in zone: TimeZone) -> HealthRange {
        HealthRange(
            startMs: HealthTimes.toMs(toStart(in: zone)),
            endMs: HealthTimes.toMs(adding(days: 1).toStart(in: zone))
        )
    }
}
