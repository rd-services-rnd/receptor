import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

final class FakeLocationSource: LocationSource, @unchecked Sendable {
    let access: FakeAccess
    let fix: LocationFix?
    private(set) var asked: (power: LocationPower, timeoutMs: Int64)?

    init(access: FakeAccess = FakeAccess(.granted), fix: LocationFix?) {
        self.access = access
        self.fix = fix
    }

    func findAccess() -> IosAccess { access.find() }
    func askAccess() async -> IosAccess { access.ask() }
    func findLast() -> LocationFix? { fix }

    func requestFix(power: LocationPower, timeoutMs: Int64) async -> LocationFix? {
        asked = (power, timeoutMs)
        return fix
    }
}

struct LocationProviderTests {
    static let fix = LocationFix(
        latitude: -33.8688197,
        longitude: 151.2092951,
        accuracyM: 4.67,
        altitudeM: nil,
        speedMps: nil,
        courseDegrees: 90.4,
        timeMs: CapabilityFixture.nowMs - 5_000
    )

    @Test func fixPrintsRoundedPositionAndAge() async throws {
        let source = FakeLocationSource(fix: Self.fix)
        let provider = LocationProvider(source: source, environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "loc fix --timeout 10 --power low --json")

        #expect(outcome == .ok(
            "{\"lat\":-33.86882,\"lon\":151.209295,\"accuracy_m\":4.7,\"bearing\":90.0,\"time\":\"2025-12-14T08:13:15Z\",\"age_s\":5}\n"
        ))
        #expect(source.asked?.power == .low)
        #expect(source.asked?.timeoutMs == 10_000)
    }

    @Test func noFixInTimeExitsWithTimeout() async throws {
        let provider = LocationProvider(source: FakeLocationSource(fix: nil), environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "loc fix --timeout 2")

        #expect(outcome == .refused(CommandFailure(exitCode: .timeout, message: "No position within 2 s.")))
    }

    @Test func unknownPowerIsAUsageError() async throws {
        let provider = LocationProvider(source: FakeLocationSource(fix: Self.fix), environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "loc fix --power max")

        #expect(outcome.exitCode == .usage)
    }

    @Test func lastWithNothingCachedIsNotFound() async throws {
        let provider = LocationProvider(source: FakeLocationSource(fix: nil), environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "loc last")

        #expect(outcome.output.hasPrefix("receptor: not-found: The phone has no recent position."))
    }

    @Test func restrictedLocationIsUnavailable() async throws {
        let source = FakeLocationSource(access: FakeAccess(.restricted), fix: Self.fix)
        let provider = LocationProvider(source: source, environment: CapabilityFixture.buildEnvironment())

        let outcome = try await CapabilityFixture.run(provider, "loc last")

        #expect(outcome.exitCode == .unavailable)
        #expect(outcome.output.hasPrefix("receptor: unavailable: iOS restricts Location on this phone."))
    }
}
