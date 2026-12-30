import Foundation
import Observation
import ReceptorCore
import UIKit

enum AppStartup {
    case waitingForFirstUnlock
    case started(AppAssembly)
    case failed
}

@MainActor
@Observable
final class AppLauncher {
    private(set) var startup = AppStartup.waitingForFirstUnlock
    @ObservationIgnored var onStart: (@MainActor () -> Void)?
    @ObservationIgnored private let createFolder: @MainActor () throws -> StorageFolder
    @ObservationIgnored private let isProtectedDataAvailable: @MainActor () -> Bool
    @ObservationIgnored private let clearEarlierInstall: @MainActor (StorageFolder) throws -> Void
    @ObservationIgnored private let buildAssembly: @MainActor (StorageFolder) throws -> AppAssembly

    init(
        createFolder: @escaping @MainActor () throws -> StorageFolder = { try StorageFolder.createDefault() },
        isProtectedDataAvailable: @escaping @MainActor () -> Bool = { UIApplication.shared.isProtectedDataAvailable },
        clearEarlierInstall: @escaping @MainActor (StorageFolder) throws -> Void = { try EarlierInstall(folder: $0).clear() },
        buildAssembly: @escaping @MainActor (StorageFolder) throws -> AppAssembly = {
            AppAssembly(folder: $0, providers: CapabilityProviders.buildAll())
        }
    ) {
        self.createFolder = createFolder
        self.isProtectedDataAvailable = isProtectedDataAvailable
        self.clearEarlierInstall = clearEarlierInstall
        self.buildAssembly = buildAssembly
    }

    var assembly: AppAssembly? {
        guard case .started(let assembly) = startup else {
            return nil
        }
        return assembly
    }

    func startIfReady() {
        guard case .waitingForFirstUnlock = startup else {
            return
        }
        do {
            let folder = try createFolder()
            let readiness = StorageReadiness.decide(
                isProtectedDataAvailable: isProtectedDataAvailable(),
                checkFiles: folder.checkFilesReadAtStart
            )
            guard readiness == .ready else {
                return
            }
            try clearEarlierInstall(folder)
            startup = .started(try buildAssembly(folder))
            onStart?()
        } catch let error as KeychainError {
            AppLog.record(.keychainDeleteFailed, code: Int(error.status))
            startup = .failed
        } catch {
            AppLog.record(.storageFolderUnavailable)
            startup = .failed
        }
    }

    func watchForUnlock(_ centre: NotificationCenter = .default) {
        let names = [
            UIApplication.protectedDataDidBecomeAvailableNotification,
            UIApplication.willEnterForegroundNotification,
            UIApplication.didBecomeActiveNotification,
        ]
        for name in names {
            centre.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.startIfReady() }
            }
        }
    }
}
