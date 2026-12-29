import Foundation

struct HealthNotes: Sendable {
    let source: any HealthReading
    let time: HealthTimes

    static let more = "There are more records. Raise --limit or move --since later."
    static let cut = "There are more records. Use --out for all of them or move --since later."

    static func buildEmpty(_ type: HealthType, when: String) -> String {
        buildEmpty([type], when: when)
    }

    static func buildEmpty(_ types: [HealthType], when: String) -> String {
        "Nothing for \(types.map(\.key).joined(separator: ", ")) was shared with Receptor or recorded \(when). iOS doesn't say which, so don't read this as no activity."
    }

    static func listAverageNotes(_ days: [HealthDay], today: CalendarDay) -> [String] {
        let known = days.filter(\.hasData)
        guard !known.isEmpty else {
            return []
        }
        let notes = [
            days.contains { $0.day == today } ? "today isn't over, so leave it out of an average." : nil,
            known.count < days.count ? "a day with no value has no record. That isn't zero, so leave it out of an average." : nil,
            known.count { $0.day != today } < StepDays.enoughDays ? StepDays.tooFewDays : nil,
        ]
        return notes.compactMap { $0.map { $0.prefix(1).uppercased() + $0.dropFirst() } }
    }

    func findLimited(_ type: HealthType, startMs: Int64) async throws -> String? {
        guard let earliestMs = try await source.listEarliestShared()[type], earliestMs > startMs else {
            return nil
        }
        let day = CalendarDay.build(HealthTimes.toDate(earliestMs), zone: time.zone)
        return "iOS shares \(type.key) only from \(day.text). Anything earlier is unknown, not missing."
    }
}
