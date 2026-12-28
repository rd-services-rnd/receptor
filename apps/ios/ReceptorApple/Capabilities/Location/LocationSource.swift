import Foundation

struct LocationFix: Sendable, Equatable {
    let latitude: Double
    let longitude: Double
    let accuracyM: Double?
    let altitudeM: Double?
    let speedMps: Double?
    let courseDegrees: Double?
    let timeMs: Int64
}

enum LocationPower: String, CaseIterable, Sendable {
    case high = "high"
    case balanced = "balanced"
    case low = "low"
}

protocol LocationSource: IosAccessSource {
    func findLast() -> LocationFix?
    func requestFix(power: LocationPower, timeoutMs: Int64) async -> LocationFix?
}
