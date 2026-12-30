import Foundation
import ReceptorCore
import Security
import Testing
import UIKit
@testable import Receptor

@MainActor
struct AppLauncherTests {
    private struct NotBuilt: Error {}

    private final class Builds {
        var count = 0
        var hasCleared = false
    }

    private func buildLauncher(_ folder: StorageFolder, isUnlocked: Bool, builds: Builds) -> AppLauncher {
        AppLauncher(
            createFolder: { folder },
            isProtectedDataAvailable: { isUnlocked },
            clearEarlierInstall: { _ in builds.hasCleared = true },
            buildAssembly: { _ in
                #expect(builds.hasCleared)
                builds.count += 1
                throw NotBuilt()
            }
        )
    }

    private func setReadable(_ isReadable: Bool, _ url: URL) throws {
        try FileManager.default.setAttributes(
            [.posixPermissions: isReadable ? 0o600 : 0],
            ofItemAtPath: url.path(percentEncoded: false)
        )
    }

    @Test func nothingIsBuiltUntilTheStoredFilesCanBeRead() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let url = temporary.folder.fileUrl(.oauth)
        try Data("{}".utf8).write(to: url)
        try setReadable(false, url)
        let builds = Builds()
        let launcher = buildLauncher(temporary.folder, isUnlocked: false, builds: builds)
        let centre = NotificationCenter()
        launcher.watchForUnlock(centre)

        launcher.startIfReady()
        centre.post(name: UIApplication.willEnterForegroundNotification, object: nil)
        #expect(builds.count == 0)
        #expect(!builds.hasCleared)
        #expect(launcher.assembly == nil)

        try setReadable(true, url)
        centre.post(name: UIApplication.protectedDataDidBecomeAvailableNotification, object: nil)
        centre.post(name: UIApplication.didBecomeActiveNotification, object: nil)
        #expect(builds.count == 1)
    }

    @Test func aLockedPhoneUnlockedOnceStartsAtOnce() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        try Data("{}".utf8).write(to: temporary.folder.fileUrl(.owner))
        let builds = Builds()
        buildLauncher(temporary.folder, isUnlocked: false, builds: builds).startIfReady()
        #expect(builds.count == 1)
    }

    @Test(arguments: [true, false])
    func aNewAppWithNoFilesStartsAtOnce(isUnlocked: Bool) throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let builds = Builds()
        buildLauncher(temporary.folder, isUnlocked: isUnlocked, builds: builds).startIfReady()
        #expect(builds.count == 1)
    }

    @Test func nothingIsBuiltWhenAnEarlierInstallCannotBeCleared() throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let builds = Builds()
        let launcher = AppLauncher(
            createFolder: { temporary.folder },
            isProtectedDataAvailable: { true },
            clearEarlierInstall: { _ in throw KeychainError(status: errSecInteractionNotAllowed) },
            buildAssembly: { _ in
                builds.count += 1
                throw NotBuilt()
            }
        )

        launcher.startIfReady()

        #expect(builds.count == 0)
        guard case .failed = launcher.startup else {
            Issue.record("The app started")
            return
        }
    }
}
