import Foundation
import Testing
@testable import ReceptorCore

@Suite("Health daily output") struct HealthDailyOutputTests {
    private static let firstDay = "2026-12-20T13:00:00Z"
    private static let secondDay = "2026-12-21T13:00:00Z"

    private let source = FakeHealthReading()

    private func lines(_ type: String) async throws -> [String] {
        let reads = HealthReads(source: source, time: HealthFixtures.times(), ownerName: HealthFixtures.ownerName)
        let call = try IosCommandCall.parse(argv: ["health", "daily", type, "--since", "2026-12-21"])
        return try await reads.buildReply(call, limit: 50).rows.map(HealthFixtures.toLine)
    }

    private func average(_ day: String, _ value: Double) -> HealthDayTotal {
        HealthDayTotal(dayStartMs: HealthFixtures.getMs(day), sum: nil, average: value, minimum: value - 1.005, maximum: value + 10, sources: ["app", "watch"])
    }

    @Test("Totals keep their fields, order and rounding", arguments: [
        ("steps", HealthQuantity.steps, #""unit":"steps","#),
        ("distance", .distance, #""unit":"m","measure":"walking and running","#),
        ("floors", .floors, #""unit":"floors","#),
        ("active_calories", .activeEnergy, #""unit":"kcal","#),
        ("hydration", .water, #""unit":"l","#),
    ])
    func totals(type: String, quantity: HealthQuantity, middle: String) async throws {
        source.totals[quantity] = [HealthFixtures.sum(Self.firstDay, 1234.5678)]
        #expect(try await lines(type) == [
            #"{"date":"2026-12-21","value":1234.57,"# + middle + #""sources":["watch"]}"#,
            #"{"date":"2026-12-22","value":null,"# + middle + #""sources":[]}"#,
        ])
    }

    @Test("Averages keep their fields, order and rounding", arguments: [
        ("resting_heart_rate", HealthQuantity.restingHeartRate, "bpm"),
        ("weight", .weight, "kg"),
    ])
    func averages(type: String, quantity: HealthQuantity, unit: String) async throws {
        source.totals[quantity] = [average(Self.secondDay, 71.238)]
        #expect(try await lines(type) == [
            #"{"date":"2026-12-21","value":null,"unit":"\#(unit)","sources":[]}"#,
            #"{"date":"2026-12-22","value":71.24,"unit":"\#(unit)","sources":["app","watch"]}"#,
        ])
    }

    @Test("Heart rate keeps its fields, order and rounding")
    func heartRate() async throws {
        source.totals[.heartRate] = [average(Self.firstDay, 71.238)]
        #expect(try await lines("heart_rate") == [
            #"{"date":"2026-12-21","avg":71.24,"min":70.23,"max":81.24,"unit":"bpm","sources":["app","watch"]}"#,
            #"{"date":"2026-12-22","avg":null,"min":null,"max":null,"unit":"bpm","sources":[]}"#,
        ])
    }

    @Test("Total energy keeps its parts, and the sources of a day without a total")
    func totalEnergy() async throws {
        source.totals[.activeEnergy] = [HealthFixtures.sum(Self.firstDay, 500.126), HealthFixtures.sum(Self.secondDay, 300)]
        source.totals[.restingEnergy] = [HealthFixtures.sum(Self.firstDay, 1600, sources: ["app"])]
        #expect(try await lines("total_calories") == [
            #"{"date":"2026-12-21","value":2100.13,"active":500.13,"resting":1600.0,"unit":"kcal","#
                + #""measure":"active and resting energy","sources":["app","watch"]}"#,
            #"{"date":"2026-12-22","value":null,"active":300.0,"resting":null,"unit":"kcal","#
                + #""measure":"active and resting energy","sources":["watch"]}"#,
        ])
    }

    @Test("Sleep keeps its fields, order and rounding")
    func sleep() async throws {
        source.records = [HealthFixtures.sleep(.core, "2026-12-20T14:00:00Z", "2026-12-20T21:20:00Z")]
        #expect(try await lines("sleep") == [
            #"{"date":"2026-12-21","value":7.33,"unit":"h","sources":["watch"]}"#,
            #"{"date":"2026-12-22","value":null,"unit":"h","sources":[]}"#,
        ])
    }

    @Test("A type with no value on any day has no rows", arguments: [
        "steps", "distance", "floors", "active_calories", "total_calories", "sleep", "heart_rate", "resting_heart_rate", "weight", "hydration",
    ])
    func empty(type: String) async throws {
        #expect(try await lines(type).isEmpty)
    }

    @Test("Active energy alone gives total energy no rows")
    func activeEnergyAlone() async throws {
        source.totals[.activeEnergy] = [HealthFixtures.sum(Self.firstDay, 500)]
        #expect(try await lines("total_calories").isEmpty)
    }
}
