import Foundation
import Testing
@testable import ReceptorCore

@Suite("Health summary command") struct HealthSummaryReplyTests {
    private let source = FakeHealthReading()

    private var reads: HealthReads {
        HealthReads(source: source, time: HealthFixtures.times(), ownerName: HealthFixtures.ownerName)
    }

    private func reply(_ argv: String...) async throws -> HealthReply {
        try await reads.buildReply(try IosCommandCall.parse(argv: ["health", "summary"] + argv), limit: 50)
    }

    private func chart(_ argv: String...) async throws -> HealthSummary {
        try await reads.getSummary(try IosCommandCall.parse(argv: ["health", "chart"] + argv))
    }

    @Test("One type gives its figures, what they average and how many days were recorded")
    func oneType() async throws {
        source.totals[.steps] = [
            HealthFixtures.dayTotal("2026-12-10", 700), HealthFixtures.dayTotal("2026-12-16", 1000), HealthFixtures.dayTotal("2026-12-20", 2000),
        ]
        let answer = try await reply("steps")
        #expect(try answer.rows.map(HealthFixtures.toLine) == [
            #"{"type":"steps","unit":"steps","from":"2026-12-15","to":"2026-12-21","days":7,"days_recorded":2,"average":1500.0,"#
                + #""average_of":"each recorded day's total","previous_average":700.0,"previous_days_recorded":1,"change":800.0,"#
                + #""highest":2000.0,"highest_date":"2026-12-20","lowest":1000.0,"lowest_date":"2026-12-16"}"#,
        ])
        #expect(answer.note == "Today is left out because it isn't finished.")
    }

    @Test("An unknown change is null and says why", arguments: [
        (String?.none, JsonValue.int(0), "Nothing was shared or recorded in the 7 days before. iOS doesn't say which."),
        ("2026-12-12T00:00:00Z", .null, "iOS shares heart_rate only from 2026-12-12, so the 7 days before can't be compared."),
    ])
    func unknownChange(sharedFrom: String?, previousDays: JsonValue, reason: String) async throws {
        source.totals[.heartRate] = [HealthFixtures.average(at: "2026-12-20", 71.4)]
        source.earliest[.heartRate] = sharedFrom.map(HealthFixtures.getMs)
        let row = try #require(try await reply("heart_rate").rows.first)
        #expect(row.find("average_of") == .string("each recorded day's average, every day counting the same"))
        #expect(row.find("previous_average") == .null)
        #expect(row.find("previous_days_recorded") == previousDays)
        #expect(row.find("change") == .null)
        #expect(row.find("change_unknown") == .string(reason))
        #expect(row.find("highest") == .null)
        #expect(row.find("highest_date") == nil)
    }

    @Test("No type gives every type with data and names the rest as unknown")
    func everyType() async throws {
        source.totals[.steps] = [HealthFixtures.dayTotal("2026-12-20", 900)]
        source.totals[.weight] = [HealthFixtures.average(at: "2026-12-20", 80)]
        let answer = try await reply("--days", "30")
        #expect(answer.rows.map { $0.find("type") } == [.string("steps"), .string("weight")])
        #expect(answer.rows.allSatisfy { $0.find("days") == .int(30) })
        let note = try #require(answer.note)
        #expect(note.contains("Nothing for distance, floors, active_calories, total_calories, exercise, sleep, heart_rate,"))
        #expect(note.contains("between 2026-11-22 and 2026-12-21. iOS doesn't say which, so don't read this as no activity."))
    }

    @Test("Nothing at all keeps the note about hidden reads")
    func empty() async throws {
        let answer = try await reply("steps")
        #expect(answer.rows.isEmpty)
        #expect(answer.empty == "Nothing for steps was shared with Receptor or recorded between 2026-12-15 and 2026-12-21. "
            + "iOS doesn't say which, so don't read this as no activity.")
    }

    @Test("The chart uses the same calculation, and has nothing to draw without data")
    func chartSummary() async throws {
        let refusal = try #require(await #expect(throws: CommandFailure.self) { try await chart("steps") })
        #expect(refusal.refusal == .notFound)
        #expect(refusal.message.contains("don't read this as no activity"))
        source.totals[.steps] = [HealthFixtures.dayTotal("2026-12-20", 900)]
        let drawn = try await chart("steps", "--days", "90")
        #expect(drawn == (try await HealthSummaries(source: source, time: HealthFixtures.times()).find(.steps, period: .quarter, sharedFromMs: nil)))
    }

    @Test("Periods and types it can't work out are usage errors", arguments: [
        (["steps", "--days", "14"], "--days takes 7, 30 or 90, got '14'"), (["steps", "--days", "week"], "--days takes 7, 30 or 90, got 'week'"),
    ])
    func usage(argv: [String], message: String) async throws {
        source.access = .notAsked
        let summary = try IosCommandCall.parse(argv: ["health", "summary"] + argv)
        let chart = try IosCommandCall.parse(argv: ["health", "chart"] + argv)
        await #expect(throws: UsageError(message)) { try await reads.buildReply(summary, limit: 50) }
        await #expect(throws: UsageError(message)) { try await reads.getSummary(chart) }
        #expect(source.askCount == 0)
    }

    @Test("A locked phone is a refusal, never an empty summary")
    func locked() async throws {
        source.failure = .locked
        let summary = try #require(await #expect(throws: CommandFailure.self) { try await reply("steps") })
        let chart = try #require(await #expect(throws: CommandFailure.self) { try await chart("steps") })
        #expect([summary.refusal, chart.refusal] == [.locked, .locked])
    }
}
