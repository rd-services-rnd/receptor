import Foundation
import ReceptorCore
import Testing
@testable import Receptor

final class FakeMotionSource: MotionSource, @unchecked Sendable {
    let access: FakeAccess
    private(set) var askedDurationMs: Int64?
    private(set) var askedRate: SensorRate?

    let steps: [String: Int]

    init(access: FakeAccess = FakeAccess(.granted), steps: [String: Int] = [:]) {
        self.access = access
        self.steps = steps
    }

    func findAccess() -> IosAccess { access.find() }
    func askAccess() async -> IosAccess { access.ask() }
    func isAvailable(_ type: SensorType) -> Bool { type != .magnetometer }

    func countSteps(_ day: StepDay) async -> Int? { steps[day.date] }

    func read(_ type: SensorType, durationMs: Int64, rate: SensorRate) async -> [SensorSample] {
        askedRate = rate
        askedDurationMs = durationMs
        let first = SensorSample(timeMs: CapabilityFixture.nowMs, values: [0.012345, -0.98, 0])
        guard durationMs > 0 else {
            return [first]
        }
        return [first, SensorSample(timeMs: CapabilityFixture.nowMs + 100, values: [0.01, -0.99, 0.001])]
    }
}

struct MotionProviderTests {
    @Test func listShowsEverySensorAndWhetherItIsThere() async throws {
        let provider = MotionProvider(source: FakeMotionSource(), environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "sensor list --fields type,available")

        #expect(outcome == .ok(
            "type\tavailable\naccelerometer\ttrue\ngyroscope\ttrue\nmagnetometer\tfalse\nmotion\ttrue\nbarometer\ttrue\npedometer\ttrue\n"
        ))
    }

    @Test func oneReadingByDefault() async throws {
        let source = FakeMotionSource()
        let provider = MotionProvider(source: source, environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "sensor read accelerometer --json")

        #expect(source.askedDurationMs == 0)
        #expect(outcome == .ok(
            "{\"type\":\"accelerometer\",\"time\":\"2025-12-14T08:13:20Z\",\"values\":[0.0123,-0.98,0.0],\"unit\":\"g\"}\n"
        ))
    }

    @Test func aDurationRecordsEverySample() async throws {
        let source = FakeMotionSource()
        let provider = MotionProvider(source: source, environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "sensor read gyroscope --duration 2s --json")

        #expect(source.askedDurationMs == 2_000)
        #expect(source.askedRate == .normal)
        #expect(outcome.output.split(separator: "\n").count == 2)
    }

    @Test func theRateReachesTheSensorAndAWrongOneIsAUsageError() async throws {
        let source = FakeMotionSource()
        let provider = MotionProvider(source: source, environment: CapabilityFixture.buildEnvironment())

        let fast = try await CapabilityFixture.run(provider, "sensor read gyroscope --duration 1s --rate fastest")
        let wrong = try await CapabilityFixture.run(provider, "sensor read gyroscope --rate quick")

        #expect(fast.exitCode == .ok)
        #expect(source.askedRate == .fastest)
        #expect(wrong.exitCode == .usage)
        #expect(wrong.output.contains("--rate is normal, ui, game or fastest"))
    }

    @Test func unknownSensorIsAUsageError() async throws {
        let provider = MotionProvider(source: FakeMotionSource(), environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "sensor read thermometer")

        #expect(outcome.exitCode == .usage)
        #expect(outcome.output.contains("unknown sensor 'thermometer'"))
    }

    @Test func missingSensorIsUnavailable() async throws {
        let provider = MotionProvider(source: FakeMotionSource(), environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "sensor read magnetometer")

        #expect(outcome.output.hasPrefix("receptor: unavailable: This phone has no magnetometer."))
    }

    @Test func pedometerNeedsMotionAccessButAccelerometerDoesNot() async throws {
        let access = FakeAccess(.denied)
        let provider = MotionProvider(source: FakeMotionSource(access: access), environment: CapabilityFixture.buildEnvironment())

        let pedometer = try await CapabilityFixture.run(provider, "sensor read pedometer")
        let accelerometer = try await CapabilityFixture.run(provider, "sensor read accelerometer")

        #expect(pedometer.exitCode == .unavailable)
        #expect(pedometer.output.hasPrefix("receptor: unavailable: iOS hasn't given Receptor access to Motion and fitness."))
        #expect(accelerometer.exitCode == .ok)
    }

    @Test func pastDaysLeaveOutTodayThePartOfADayIosKeptAndDaysWithNoCount() async throws {
        let source = FakeMotionSource(steps: [
            "2025-12-07": 4_000, "2025-12-08": 12_000, "2025-12-09": 9_000, "2025-12-10": 0, "2025-12-12": 10_500, "2025-12-14": 300,
        ])
        let provider = MotionProvider(source: source, environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "sensor read pedometer --days 7")

        #expect(outcome == .ok(
            "date\tsteps\n2025-12-08\t12000\n2025-12-09\t9000\n2025-12-12\t10500\n\(StepDays.sourceNote)\n"
        ))
    }

    @Test func tooFewDaysSaysSo() async throws {
        let provider = MotionProvider(
            source: FakeMotionSource(steps: ["2025-12-12": 8_000, "2025-12-13": 9_000]), environment: CapabilityFixture.buildEnvironment()
        )
        let two = try await CapabilityFixture.run(provider, "sensor read pedometer --days 7")
        let none = try await CapabilityFixture.run(
            MotionProvider(source: FakeMotionSource(), environment: CapabilityFixture.buildEnvironment()), "sensor read pedometer --days 7"
        )

        #expect(two.output.hasSuffix(StepDays.listNotes(counted: 2).joined(separator: "\n") + "\n"))
        #expect(none.output.hasPrefix(StepDays.emptyText))
    }

    @Test(arguments: [
        "sensor read gyroscope --days 3", "sensor read pedometer --days 8", "sensor read pedometer --days 0",
        "sensor read pedometer --days 3 --duration 5s", "sensor read pedometer --days 3 --rate ui",
    ])
    func daysTakesOneToSevenAndOnlyThePedometer(line: String) async throws {
        let provider = MotionProvider(source: FakeMotionSource(), environment: CapabilityFixture.buildEnvironment())

        #expect(try await CapabilityFixture.run(provider, line).exitCode == .usage)
    }

    @Test func tooLongADurationIsAUsageError() async throws {
        let provider = MotionProvider(source: FakeMotionSource(), environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "sensor read motion --duration 5m")

        #expect(outcome.exitCode == .usage)
    }
}
