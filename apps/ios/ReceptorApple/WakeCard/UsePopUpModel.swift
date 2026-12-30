import Foundation
import Observation
import ReceptorCore
import UIKit

@MainActor
@Observable
final class UsePopUpModel {
    private(set) var isOn: Bool

    @ObservationIgnored private let store: VersionedFileStore<UsePopUps>
    @ObservationIgnored private let clock: any Clock
    @ObservationIgnored private let isUnlocked: @MainActor () -> Bool
    @ObservationIgnored private let isAsking: @MainActor () -> Bool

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
        isOn = store.find().isOn
    }

    func turn(isOn: Bool) {
        _ = store.change { ($0.with(isOn: isOn), true) }
        self.isOn = store.find().isOn
    }

    func claim(_ use: AgentUse, isCardShown: Bool) -> Bool {
        let canShow = isCardShown && isUnlocked() && !isAsking()
        return store.change { $0.adding(use, canShow: canShow, atMs: clock.nowMs()) } ?? false
    }
}
