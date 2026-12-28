import Foundation
import ReceptorCore
import Testing
@testable import Receptor

final class FakeMotionSource: MotionSource, @unchecked Sendable {
    let access: FakeAccess
    private(set) var askedDurationMs: Int64?
    private(set) var askedRate: SensorRate?

    init(access: FakeAccess = FakeAccess(.granted)) {
        self.access = access
    }

    func findAccess() -> IosAccess { access.find() }
    func askAccess() async -> IosAccess { access.ask() }
    func isAvailable(_ type: SensorType) -> Bool { type != .magnetometer }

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

    @Test func tooLongADurationIsAUsageError() async throws {
        let provider = MotionProvider(source: FakeMotionSource(), environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "sensor read motion --duration 5m")

        #expect(outcome.exitCode == .usage)
    }
}
