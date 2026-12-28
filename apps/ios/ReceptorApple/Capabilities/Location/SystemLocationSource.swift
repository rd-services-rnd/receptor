import CoreLocation
import Foundation
import ReceptorCore

final class SystemLocationSource: LocationSource, @unchecked Sendable {
    func findAccess() -> IosAccess {
        let manager = CLLocationManager()
        switch manager.authorizationStatus {
        case .notDetermined: return .notAsked
        case .restricted: return .restricted
        case .denied: return .denied
        case .authorizedAlways, .authorizedWhenInUse:
            return manager.accuracyAuthorization == .reducedAccuracy ? .limited : .granted
        @unknown default: return .denied
        }
    }

    func askAccess() async -> IosAccess {
        await LocationRequest.askWhenInUse()
        return findAccess()
    }

    func findLast() -> LocationFix? {
        CLLocationManager().location.map(Self.toFix)
    }

    func requestFix(power: LocationPower, timeoutMs: Int64) async -> LocationFix? {
        await LocationRequest.requestOne(accuracy: Self.toAccuracy(power), timeoutMs: timeoutMs).map(Self.toFix)
    }

    private static func toAccuracy(_ power: LocationPower) -> CLLocationAccuracy {
        switch power {
        case .high: kCLLocationAccuracyBest
        case .balanced: kCLLocationAccuracyHundredMeters
        case .low: kCLLocationAccuracyKilometer
        }
    }

    private static func toFix(_ location: CLLocation) -> LocationFix {
        LocationFix(
            latitude: location.coordinate.latitude,
            longitude: location.coordinate.longitude,
            accuracyM: location.horizontalAccuracy >= 0 ? location.horizontalAccuracy : nil,
            altitudeM: location.verticalAccuracy >= 0 ? location.altitude : nil,
            speedMps: location.speed >= 0 ? location.speed : nil,
            courseDegrees: location.course >= 0 ? location.course : nil,
            timeMs: CommandTime.toMs(location.timestamp)
        )
    }
}
