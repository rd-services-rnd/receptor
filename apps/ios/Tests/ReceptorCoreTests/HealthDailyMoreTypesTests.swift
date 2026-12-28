import Foundation
import Testing
@testable import ReceptorCore

@Suite("Health daily for workouts, nutrition and body measurements") struct HealthDailyMoreTypesTests {
    private static let firstDay = "2026-12-20T13:00:00Z"
    private static let secondDay = "2026-12-21T13:00:00Z"

    private let source = FakeHealthReading()

    private func lines(_ type: String) async throws -> [String] {
        let reads = HealthReads(source: source, time: HealthFixtures.times(), ownerName: HealthFixtures.ownerName)
        let call = try IosCommandCall.parse(argv: ["health", "daily", type, "--since", "2026-12-21"])
        return try await reads.buildReply(call, limit: 50).rows.map(HealthFixtures.toLine)
    }

    @Test("Body measurements are the average of each day", arguments: [
        ("heart_rate_variability", HealthQuantity.heartRateVariability, #""unit":"ms","measure":"SDNN","#),
        ("vo2_max", .vo2Max, #""unit":"ml/kg/min","#),
        ("body_fat", .bodyFat, #""unit":"%","#),
    ])
    func averages(type: String, quantity: HealthQuantity, middle: String) async throws {
        source.totals[quantity] = [HealthFixtures.average(Self.firstDay, 41.236)]
        #expect(try await lines(type) == [
            #"{"date":"2026-12-21","value":41.24,"# + middle + #""sources":["watch"]}"#,
            #"{"date":"2026-12-22","value":null,"# + middle + #""sources":[]}"#,
        ])
    }

    @Test("Workouts give minutes and a count, and an overlapping recording counts once")
    func workouts() async throws {
        source.records = [
            HealthFixtures.workout("2026-12-20T20:00:00Z", "2026-12-20T20:45:00Z"),
            HealthFixtures.workout("2026-12-20T20:30:00Z", "2026-12-20T21:00:00Z", source: "app"),
            HealthFixtures.workout("2026-12-21T06:00:00Z", "2026-12-21T06:20:30Z"),
        ]
        let measure = #""unit":"min","measure":"workout time from start to end","#
        #expect(try await lines("exercise") == [
            #"{"date":"2026-12-21","value":80.5,"count":2,"# + measure + #""sources":["app","watch"]}"#,
            #"{"date":"2026-12-22","value":null,"count":null,"# + measure + #""sources":[]}"#,
        ])
    }

    @Test("A workout over midnight is split between the days and counted on the day it started")
    func workoutAtMidnight() async throws {
        source.records = [HealthFixtures.workout("2026-12-21T12:40:00Z", "2026-12-21T13:30:00Z")]
        let days = try await HealthDays(source: source, zone: HealthFixtures.melbourne, sleepDay: .midnightToMidnight).list(
            .workouts, first: CalendarDay(year: 2026, month: 12, day: 21), last: CalendarDay(year: 2026, month: 12, day: 22)
        )
        #expect(days.map(\.value) == [20, 30])
        #expect(days.map(\.detail) == [.workouts(count: 1), .workouts(count: 0)])
    }

    @Test("Nutrition gives energy and the three nutrients, and a missing one is unknown")
    func nutrition() async throws {
        source.totals[.dietaryEnergy] = [HealthFixtures.sum(Self.firstDay, 2104.4, sources: ["app"])]
        source.totals[.protein] = [HealthFixtures.sum(Self.firstDay, 120.126, sources: ["diary"]), HealthFixtures.sum(Self.secondDay, 30)]
        source.totals[.carbohydrate] = [HealthFixtures.sum(Self.firstDay, 210, sources: ["app"])]
        let shown = try await lines("nutrition")
        #expect(shown == [
            #"{"date":"2026-12-21","value":2104.4,"unit":"kcal","protein_g":120.13,"carbohydrate_g":210.0,"fat_g":null,"sources":["app","diary"]}"#,
            #"{"date":"2026-12-22","value":null,"unit":"kcal","protein_g":30.0,"carbohydrate_g":null,"fat_g":null,"sources":["watch"]}"#,
        ])
    }
}
