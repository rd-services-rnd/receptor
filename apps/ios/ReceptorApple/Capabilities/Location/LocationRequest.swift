import CoreLocation
import Foundation

@MainActor
final class LocationRequest: NSObject, CLLocationManagerDelegate {
    private static let askTimeoutMs: Int64 = 60_000

    private let manager = CLLocationManager()
    private var continuation: CheckedContinuation<CLLocation?, Never>?
    private var isWaitingForAccess = false

    static func requestOne(accuracy: CLLocationAccuracy, timeoutMs: Int64) async -> CLLocation? {
        let request = LocationRequest()
        request.manager.desiredAccuracy = accuracy
        return await request.wait(timeoutMs: timeoutMs) { $0.manager.requestLocation() }
    }

    static func askWhenInUse() async {
        let request = LocationRequest()
        request.isWaitingForAccess = true
        _ = await request.wait(timeoutMs: askTimeoutMs) { $0.manager.requestWhenInUseAuthorization() }
    }

    private override init() {
        super.init()
        manager.delegate = self
    }

    private func wait(timeoutMs: Int64, start: (LocationRequest) -> Void) async -> CLLocation? {
        await withCheckedContinuation { continuation in
            self.continuation = continuation
            start(self)
            Task { @MainActor in
                do {
                    try await Task.sleep(for: .milliseconds(timeoutMs))
                } catch {
                    AppLog.record(.locationWaitEnded)
                }
                self.finish(nil)
            }
        }
    }

    private func finish(_ location: CLLocation?) {
        manager.stopUpdatingLocation()
        continuation?.resume(returning: location)
        continuation = nil
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        let last = locations.last
        MainActor.assumeIsolated { finish(last) }
    }

    nonisolated func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        MainActor.assumeIsolated {
            AppLog.record(.locationFixFailed)
            if !isWaitingForAccess {
                finish(nil)
            }
        }
    }

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let status = manager.authorizationStatus
        MainActor.assumeIsolated {
            if isWaitingForAccess && status != .notDetermined {
                finish(nil)
            }
        }
    }
}
