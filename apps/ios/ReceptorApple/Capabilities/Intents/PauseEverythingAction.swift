import Foundation
import ReceptorCore

enum PauseEverythingAction {
    @MainActor
    static func perform() async throws {
        let model = try AppAssembly.current?.model ?? buildModel()
        await model.pauseEverything()
        guard model.state.pause.isPaused else {
            throw PauseIntentError.notPaused
        }
    }

    @MainActor
    private static func buildModel() throws -> OwnerModel {
        let folder: StorageFolder
        do {
            folder = try StorageFolder.createDefault()
        } catch {
            AppLog.record(.pauseIntentStorageUnavailable)
            throw PauseIntentError.notPaused
        }
        let clock = SystemClock()
        return OwnerModel(
            ownerStore: FileOwnerStore(folder: folder),
            oauthStore: FileOAuthStore(folder: folder),
            audit: AuditLog(store: FileAuditStore(folder: folder), clock: clock),
            biometric: BiometricGate(),
            clock: clock,
            status: FileStatusPublisher(folder: folder)
        )
    }
}
