import Foundation
import Testing
@testable import ReceptorCore

@Suite("Health summary wording") struct HealthSummaryTextTests {
    private static let locale = Locale(identifier: "en_AU")

    private func text(_ type: HealthType, _ average: Double, earlier: HealthEarlier = .noData, period: HealthPeriod = .week, values: [Double?] = []) -> HealthSummaryText {
        let first = CalendarDay(year: 2026, month: 12, day: 15)
        let days = (0..<period.days).map { index in
            let day = first.adding(days: index)
            return HealthSummaryDay(
                day: day,
                startMs: day.toRange(in: HealthFixtures.melbourne).startMs,
                value: index < values.count ? values[index] : nil
            )
        }
        let summary = HealthSummary(type: type, period: period, days: days, average: average, earlier: earlier)
        return HealthSummaryText(summary, zone: HealthFixtures.melbourne, locale: Self.locale)
    }

    @Test("Each type's figure says what it is", arguments: [
        (HealthType.steps, 8311.0, "Steps", "8,311 a day"),
        (.distance, 5420, "Distance", "5.42 km a day"),
        (.floors, 12.3, "Floors", "12.3 a day"),
        (.activeCalories, 512, "Active energy", "512 kcal a day"),
        (.totalCalories, 2210, "Total energy", "2,210 kcal a day"),
        (.exercise, 32, "Workouts", "32 min on workout days"),
        (.sleep, 7.2, "Sleep", "7 h 12 min a day"),
        (.heartRate, 71, "Heart rate", "71 bpm on average"),
        (.restingHeartRate, 58, "Resting heart rate", "58 bpm on average"),
        (.heartRateVariability, 48, "Heart rate variability", "48 ms on average"),
        (.vo2Max, 41.2, "VO2 max", "41.2 ml/kg/min on average"),
        (.weight, 80, "Weight", "80 kg on average"),
        (.bodyFat, 21.3, "Body fat", "21.3% on average"),
        (.nutrition, 2104, "Nutrition", "2,104 kcal a day"),
        (.hydration, 1.85, "Water", "1.85 L a day"),
    ])
    func figures(type: HealthType, average: Double, title: String, figure: String) {
        #expect(text(type, average).title == title)
        #expect(text(type, average).figure == figure)
    }

    @Test("Sleep lengths leave out an empty part", arguments: [(8.0, "8 h a day"), (0.75, "45 min a day"), (6.999, "7 h a day")])
    func lengths(hours: Double, figure: String) {
        #expect(text(.sleep, hours).figure == figure)
    }

    @Test("The change is only described", arguments: [
        (HealthType.steps, 8311.0, HealthEarlier.average(7520, daysRecorded: 7), "791 more than the 7 days before"),
        (.steps, 7520, .average(8311, daysRecorded: 7), "791 fewer than the 7 days before"),
        (.steps, 7520, .average(7520, daysRecorded: 7), "The same as the 7 days before"),
        (.distance, 5000, .average(5400, daysRecorded: 7), "0.4 km less than the 7 days before"),
        (.sleep, 7.2, .average(7, daysRecorded: 7), "12 min more than the 7 days before"),
        (.heartRate, 71, .average(69, daysRecorded: 7), "2 bpm higher than the 7 days before"),
        (.weight, 80.2, .average(80.4, daysRecorded: 7), "0.2 kg lower than the 7 days before"),
        (.steps, 7520, .noData, "No data for the 7 days before, so no change is shown"),
        (.steps, 7520, .notShared(from: "2026-12-10"), "iOS shares only recent data, so no change is shown"),
    ])
    func changes(type: HealthType, average: Double, earlier: HealthEarlier, expected: String) {
        #expect(text(type, average, earlier: earlier).change == expected)
    }

    @Test("The details name the period, the days and the highest day")
    func details() {
        let steps = text(.steps, 1500, earlier: .average(1400, daysRecorded: 7), values: [1000, nil, 2000])
        #expect(steps.period == "15 December to 21 December")
        #expect(steps.highest == "2,000 on 17 December")
        #expect(steps.earlier == "1,400 a day")
        #expect(steps.spoken == "Steps, 1,500 a day, 100 more than the 7 days before")
        #expect(text(.steps, 1500).earlier == "Unknown")
        #expect(text(.steps, 1500).highest == nil)
    }

    @Test("The days recorded include the earlier days, unless iOS doesn't share them", arguments: [
        (HealthEarlier.average(1400, daysRecorded: 1), "2 of 7, and 1 of 7 before"),
        (.noData, "2 of 7, and 0 of 7 before"),
        (.notShared(from: "2026-12-10"), "2 of 7"),
    ])
    func daysRecorded(earlier: HealthEarlier, expected: String) {
        #expect(text(.steps, 1500, earlier: earlier, values: [1000, nil, 2000]).daysRecorded == expected)
    }

    @Test("A missing day is spoken as no data")
    func spokenDays() throws {
        let summary = HealthSummaryDay(day: CalendarDay(year: 2026, month: 12, day: 16), startMs: HealthFixtures.toStartMs("2026-12-16"), value: nil)
        #expect(text(.steps, 1).buildSpokenDay(summary) == "16 December, no data")
        let walked = HealthSummaryDay(day: summary.day, startMs: summary.startMs, value: 1)
        #expect(text(.steps, 1).buildSpokenDay(walked) == "16 December, 1 step")
    }

    @Test("Only types where it is true say an iPhone and an Apple Watch aren't counted twice")
    func countedOnce() {
        let once = HealthSummaries.types.filter { text($0, 1).caption.contains("Apple Watch") }
        #expect(once == [.steps, .distance, .floors, .activeCalories, .totalCalories, .exercise, .sleep])
        #expect(text(.steps, 1).caption == "The average counts only days with data. An iPhone and an Apple Watch aren’t counted twice.")
        #expect(text(.heartRate, 1).caption == "The average counts only days with data.")
    }

    @Test("The last line names the device")
    func origin() {
        #expect(HealthSummaryText.buildOrigin(device: "iPad")
            == "Worked out on this iPad from Apple Health. Receptor doesn’t save it. Not medical advice.")
    }

    @Test("Nothing judges a figure or gives advice")
    func neutral() {
        let judging = ["normal", "healthy", "good", "bad", "should", "target", "goal", "warning", "too high", "too low", "better", "worse"]
        for type in HealthSummaries.types {
            let shown = [text(type, 9, earlier: .average(5, daysRecorded: 7)), text(type, 5, earlier: .average(9, daysRecorded: 7))]
                .flatMap { [$0.figure, $0.change, $0.caption, $0.method] }.joined(separator: " ").lowercased()
            #expect(judging.filter(shown.contains) == [])
        }
    }
}
