import Foundation
import ReceptorCore
import UIKit

@MainActor
final class UsePopUpModel {
    private let store: VersionedFileStore<UsePopUps>
    private let clock: any Clock
    private let isUnlocked: @MainActor () -> Bool
    private let isAsking: @MainActor () -> Bool

    init(
        folder: StorageFolder,
        clock: any Clock,
        isUnlocked: @escaping @MainActor () -> Bool = { UIApplication.shared.isProtectedDataAvailable },
        isAsking: @escaping @MainActor () -> Bool
    ) {
        store = VersionedFileStore(folder: folder, name: .usePopUps, unreadableName: .usePopUpsUnreadable)
        self.clock = clock
        self.isUnlocked = isUnlocked
        self.isAsking = isAsking
    }

    func claim(_ use: AgentUse, hasPlace: Bool) -> Bool {
        let canShow = hasPlace && isUnlocked() && !isAsking()
        return store.change { $0.adding(use, canShow: canShow, atMs: clock.nowMs()) } ?? false
    }
}
