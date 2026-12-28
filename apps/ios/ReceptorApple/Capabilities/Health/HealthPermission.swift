import HealthKit
import ReceptorCore

protocol HealthPermitting: Sendable {
    func isAvailable() -> Bool
    func findAccess() async -> HealthAccess
    func askAccess() async -> HealthAccess
}

struct SystemHealthPermission: HealthPermitting {
    let store: HKHealthStore

    init(store: HKHealthStore = HKHealthStore()) {
        self.store = store
    }

    func isAvailable() -> Bool {
        HKHealthStore.isHealthDataAvailable()
    }

    func findAccess() async -> HealthAccess {
        guard isAvailable() else {
            return .notOnDevice
        }
        do {
            let status = try await store.statusForAuthorizationRequest(
                toShare: HealthStoreTypes.writable,
                read: HealthStoreTypes.readable
            )
            return status == .shouldRequest ? .notAsked : .asked
        } catch {
            AppLog.record(.healthStatusUnknown)
            return .asked
        }
    }

    func askAccess() async -> HealthAccess {
        guard isAvailable() else {
            return .notOnDevice
        }
        guard await AppActivity().waitUntilActive() else {
            return .notAsked
        }
        do {
            try await store.requestAuthorization(toShare: HealthStoreTypes.writable, read: HealthStoreTypes.readable)
        } catch {
            AppLog.record(.iosAccessAskFailed)
        }
        return await findAccess()
    }
}

struct HealthAccessSource: IosAccessSource {
    let store = HKHealthStore()

    func findAccess() -> IosAccess {
        guard HKHealthStore.isHealthDataAvailable() else {
            return .notOnDevice
        }
        let isAnswered = HealthStoreTypes.writable.allSatisfy { store.authorizationStatus(for: $0) != .notDetermined }
        return isAnswered ? .asked : .notAsked
    }

    func askAccess() async -> IosAccess {
        _ = await SystemHealthPermission(store: store).askAccess()
        return findAccess()
    }
}
