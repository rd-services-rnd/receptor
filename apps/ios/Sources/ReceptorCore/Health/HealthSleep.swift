struct HealthSleep: Sendable {
    private static let msPerHour = 3_600_000.0

    private let asleep: [HealthRange]

    init(_ records: [HealthRecord]) {
        asleep = HealthSpans.merge(records.compactMap(Self.findAsleep))
    }

    func findHours(within range: HealthRange) -> Double? {
        let sleptMs = HealthSpans.sumMs(asleep, within: range)
        return sleptMs > 0 ? Double(sleptMs) / Self.msPerHour : nil
    }

    private static func findAsleep(_ record: HealthRecord) -> HealthRange? {
        guard case .sleep(let stage) = record.body, stage.isAsleep, record.endMs > record.startMs else {
            return nil
        }
        return HealthRange(startMs: record.startMs, endMs: record.endMs)
    }
}
