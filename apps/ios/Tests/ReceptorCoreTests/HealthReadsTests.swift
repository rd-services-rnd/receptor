import Foundation
import Testing
@testable import ReceptorCore

@Suite("Health reads") struct HealthReadsTests {
    private let source = FakeHealthReading()

    private func reply(_ argv: [String], limit: Int = 50) async throws -> HealthReply {
        let reads = HealthReads(source: source, time: HealthFixtures.times(), ownerName: HealthFixtures.ownerName)
        return try await reads.buildReply(try IosCommandCall.parse(argv: ["health"] + argv), limit: limit)
    }

    private func failure(_ argv: [String]) async throws -> CommandFailure {
        try #require(await #expect(throws: CommandFailure.self) { try await reply(argv) })
    }

    @Test("Values carry Android's field names and units, and say what Apple measures", arguments: [
        (HealthType.weight, 82.4, "weight", JsonValue.string("82.4 kg")),
        (.height, 1.8, "height", .string("1.8 meters")),
        (.bodyFat, 18.5, "percentage", .string("18.5%")),
        (.activeCalories, 450, "energy", .string("450.0 kcal")),
        (.distance, 1234.5678, "distance", .string("1234.568 meters")),
        (.distance, 10, "measure", .string("walking and running")),
        (.hydration, 0.25, "volume", .string("0.25 L")),
        (.steps, 812, "count", .int(812)),
        (.floors, 3, "floors", .double(3)),
        (.restingHeartRate, 57.6, "beats_per_minute", .int(58)),
        (.heartRateVariability, 41.23456, "heart_rate_variability_millis", .double(41.235)),
        (.heartRateVariability, 41, "measure", .string("SDNN")),
        (.vo2Max, 44.1, "vo2_milliliters_per_minute_kilogram", .double(44.1)),
        (.bloodGlucose, 5.38432, "level", .string("5.384 mmol/L")),
        (.oxygenSaturation, 97, "percentage", .string("97.0%")),
        (.respiratoryRate, 14.5, "rate", .double(14.5)),
        (.bodyTemperature, 36.8, "temperature", .string("36.8 Celsius")),
        (.speed, 2.75, "measure", .string("walking, running and cycling speed")),
        (.power, 210, "measure", .string("running and cycling power")),
    ])
    func amounts(type: HealthType, value: Double, field: String, expected: JsonValue) async throws {
        source.records = [HealthFixtures.amount(type, value)]
        let row = try #require(try await reply(["read", type.key]).rows.first)
        #expect(row.find(field) == expected)
        #expect(row.find("source") == .string("app"))
    }

    @Test("Heart rate keeps Android's samples shape")
    func heartRate() async throws {
        source.records = [HealthFixtures.amount(.heartRate, 71.6)]
        let row = try #require(try await reply(["read", "heart_rate"]).rows.first)
        #expect(row.find("samples") == .array([.object(["beats_per_minute": .int(72), "time": .string("2026-12-21T22:00:00Z")])]))
    }

    @Test("Speed and power keep Android's samples shape", arguments: [
        (HealthType.speed, 2.75, "speed", "2.75 meters/sec"), (.power, 210, "power", "210.0 Watts"),
    ])
    func samples(type: HealthType, value: Double, field: String, text: String) async throws {
        source.records = [HealthFixtures.amount(type, value)]
        let row = try #require(try await reply(["read", type.key]).rows.first)
        #expect(row.find("samples") == .array([.object([field: .string(text), "time": .string("2026-12-21T22:00:00Z")])]))
        #expect(row.find("start_time") != nil && row.find("end_time") != nil)
    }

    @Test("A blood pressure reading is one row with both values")
    func bloodPressure() async throws {
        let timeMs = HealthFixtures.getMs("2026-12-21T22:00:00Z")
        let body = HealthRecordBody.bloodPressure(systolicMmHg: 120, diastolicMmHg: 80.5)
        source.records = [HealthRecord(startMs: timeMs, endMs: timeMs, source: "cuff", body: body)]
        let rows = try await reply(["read", "blood_pressure"]).rows
        #expect(try rows.map(HealthFixtures.toLine) == [
            #"{"time":"2026-12-21T22:00:00Z","systolic":"120.0 mmHg","diastolic":"80.5 mmHg","source":"cuff"}"#,
        ])
    }

    @Test("The types with single readings only have no daily values, summary or chart", arguments: [
        HealthType.bloodPressure, .bloodGlucose, .oxygenSaturation, .respiratoryRate, .bodyTemperature, .speed, .power,
    ])
    func readingsOnly(type: HealthType) async throws {
        #expect(!HealthSummaries.types.contains(type))
        #expect(!type.isWritable)
        await #expect(throws: UsageError.self) { try await reply(["daily", type.key]) }
        await #expect(throws: UsageError.self) { try await reply(["summary", type.key]) }
    }

    @Test("Blood oxygen and breathing rate use everyday names")
    func labels() {
        #expect(HealthType.oxygenSaturation.label == "Blood oxygen")
        #expect(HealthType.respiratoryRate.label == "Breathing rate")
        #expect(HealthType.bloodPressure.label == "Blood pressure")
    }

    @Test("A locked phone refuses with the locked reason and never looks empty", arguments: [
        ["read", "steps"], ["daily", "steps"], ["daily", "sleep"], ["daily", "total_calories"],
    ])
    func locked(argv: [String]) async throws {
        source.failure = .locked
        let refusal = try await failure(argv)
        #expect(refusal.refusal == .locked)
        #expect(refusal.hint == "Try again once the phone is unlocked.")
    }

    @Test("An empty result never claims there was no activity", arguments: [["read", "steps"], ["daily", "steps"]])
    func empty(argv: [String]) async throws {
        let answer = try await reply(argv)
        #expect(answer.rows.isEmpty)
        #expect(answer.empty.hasPrefix("Nothing for steps was shared with Receptor or recorded "))
        #expect(answer.empty.hasSuffix("iOS doesn't say which, so don't read this as no activity."))
    }

    @Test("Apple's sheet is asked for once, and a closed app says to open Receptor")
    func notAsked() async throws {
        source.access = .notAsked
        source.answer = .notAsked
        let refusal = try await failure(["read", "steps"])
        #expect(refusal.refusal == .unavailable)
        #expect(refusal.hint?.contains("open Receptor") == true)
        #expect(source.askCount == 1)
        source.answer = .asked
        #expect(try await reply(["read", "steps"]).rows.isEmpty)
    }

    @Test("A device without Apple Health says so")
    func notOnDevice() async throws {
        source.access = .notOnDevice
        #expect(try await failure(["types"]).refusal == .unavailable)
        #expect(source.askCount == 0)
    }

    @Test("A grant limited to recent history reports its first day")
    func limitedHistory() async throws {
        source.earliest = [.steps: HealthFixtures.getMs("2026-12-19T13:00:00Z")]
        let note = "iOS shares steps only from 2026-12-20. Anything earlier is unknown, not missing."
        #expect(try await reply(["daily", "steps"]).note == note)
        #expect(try await reply(["read", "steps"]).note == nil)
        #expect(try await reply(["read", "steps", "--since", "2026-12-01"]).note == note)
    }

    @Test("More records than the limit says so")
    func limit() async throws {
        source.records = (0..<3).map { _ in HealthFixtures.amount(.weight, 80) }
        let answer = try await reply(["read", "weight"], limit: 2)
        #expect(answer.rows.count == 2)
        #expect(answer.note == "There are more records. Raise --limit or move --since later.")
    }

    @Test("Usage errors", arguments: [
        (["read", "ecg"], "unknown type 'ecg'; see 'receptor health types'"),
        (["read", "total_calories"], "the record type total_calories has no single records on iPhone; use 'receptor health daily total_calories'"),
        (["read", "steps", "--since", "2027-01-01"], "--since is in the future"),
        (["daily", "steps", "--since", "2026-12-20", "--until", "2026-12-19"], "--until is before --since"),
        (["daily", "steps", "--since", "2024-01-01"], "at most a year at a time"),
    ])
    func usage(argv: [String], message: String) async throws {
        await #expect(throws: UsageError(message)) { try await reply(argv) }
    }

    @Test("The types list covers every type, marks writable ones and never claims a read was allowed")
    func types() async throws {
        source.earliest = [.sleep: HealthFixtures.getMs("2026-12-01T00:00:00Z")]
        let answer = try await reply(["types"])
        #expect(answer.rows.map { $0.find("type") } == HealthType.allCases.map { .string($0.key) })
        let writable = answer.rows.filter { $0.find("writable") == .bool(true) }.map { $0.find("type") }
        #expect(writable == [.string("exercise"), .string("weight"), .string("body_fat"), .string("nutrition")])
        #expect(answer.rows.allSatisfy { $0.find("readable") == nil })
        #expect(answer.rows[6].find("shared_from") == .string("2026-12-01T00:00:00Z"))
        #expect(answer.note == "iOS doesn't tell Receptor which types Alex allowed it to read.")
    }
}
