import Foundation
import Observation
import ReceptorCore

@MainActor
@Observable
final class PhotoSearchModel {
    private(set) var settings = PhotoSearchSettings()
    private(set) var indexSizeBytes: Int64 = 0
    private(set) var hasPendingDeletion = false
    private(set) var isBusy = false
    private(set) var errorMessage: String?
    @ObservationIgnored private let index: PhotoSearchIndex
    @ObservationIgnored private let actions: PhotoSearchOwnerActions
    @ObservationIgnored private let onActivityChanged: @MainActor () -> Void

    init(index: PhotoSearchIndex, actions: PhotoSearchOwnerActions, onActivityChanged: @escaping @MainActor () -> Void = {}) {
        self.onActivityChanged = onActivityChanged
        self.index = index
        self.actions = actions
    }

    static func shouldShowSection(
        isPhotosOnPhone: Bool, settings: PhotoSearchSettings, indexSizeBytes: Int64, hasPendingDeletion: Bool
    ) -> Bool {
        isPhotosOnPhone || settings.isAnyOn || indexSizeBytes > 0 || hasPendingDeletion
    }

    func refresh() async {
        let file = await index.readSettingsFile()
        settings = file.settings
        hasPendingDeletion = !file.pendingDeletion.isEmpty
        indexSizeBytes = await index.indexSizeBytes()
        if hasPendingDeletion {
            errorMessage = PhotoSearchCopy.deleteFailedMessage
        } else if errorMessage == PhotoSearchCopy.deleteFailedMessage {
            errorMessage = nil
        }
    }

    func setSwitch(_ switchKind: PhotoSearchSwitch, isOn: Bool, biometry: Biometry?) async {
        guard !isBusy else { return }
        isBusy = true
        errorMessage = nil
        defer { isBusy = false }
        switch await actions.setSwitch(switchKind, isOn: isOn) {
        case .notProven(let outcome):
            errorMessage = ProofMessage.find(.notProven(outcome), biometry: biometry)
        case .saveFailed:
            errorMessage = PhotoSearchCopy.saveFailedMessage
        case .applied(let result):
            onActivityChanged()
            await refresh()
            if result.isDeletionPending { errorMessage = PhotoSearchCopy.deleteFailedMessage }
        }
    }

    func clearIndex() async {
        guard !isBusy else { return }
        isBusy = true
        errorMessage = nil
        defer { isBusy = false }
        switch await actions.clearIndex() {
        case .saveFailed:
            errorMessage = PhotoSearchCopy.saveFailedMessage
        case .applied(let result):
            onActivityChanged()
            await refresh()
            if result.isDeletionPending { errorMessage = PhotoSearchCopy.deleteFailedMessage }
        }
    }
}
