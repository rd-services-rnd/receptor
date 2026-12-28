struct HealthExercise: Sendable {
    private let workouts: [HealthRange]

    init(_ records: [HealthRecord]) {
        workouts = HealthSpans.merge(
            records.filter { $0.endMs > $0.startMs }.map { HealthRange(startMs: $0.startMs, endMs: $0.endMs) }
        )
    }

    func findMinutes(within range: HealthRange) -> Double? {
        let activeMs = HealthSpans.sumMs(workouts, within: range)
        return activeMs > 0 ? Double(activeMs) / Double(HealthTimes.msPerMinute) : nil
    }

    func countStarted(within range: HealthRange) -> Int {
        workouts.count { $0.startMs >= range.startMs && $0.startMs < range.endMs }
    }
}
