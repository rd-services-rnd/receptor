import ReceptorCore
import SwiftUI

struct ShareFolderView<Header: View>: View {
    @Environment(SharedFilesModel.self) private var sharedFiles
    let title: String
    let line: String
    let skipLabel: String
    let onPick: @MainActor (PickedItem) async -> String?
    let onSkip: () -> Void
    @ViewBuilder let header: () -> Header
    @State private var message: String?
    @State private var isSaving = false

    var body: some View {
        CardScreen {
            ScreenHeading(title: title).cardTextInset()
            header()
            Card {
                IconRow(symbolName: IosAbility.files.symbolName, title: line).cardRow()
            }
            if let message {
                Card {
                    ProofErrorRow(message: message).cardRow()
                }
            }
            PageActionsAtLargeText { actions }
        }
        .titledByHeading(title)
        .actionsAtStandardText { actions }
        .screenId(ScreenIds.shareFolder)
    }

    @ViewBuilder
    private var actions: some View {
        FolderPickButtons(isDisabled: isSaving, onPick: use, onFailure: { message = ShareFolderText.notOpened })
        Button(skipLabel, action: onSkip)
            .buttonStyle(QuietButtonStyle())
            .disabled(isSaving)
            .accessibilityIdentifier(ScreenIds.shareFolderSkip)
    }

    private func use(_ url: URL) {
        guard let picked = sharedFiles.pick(url) else {
            message = ShareFolderText.notOpened
            return
        }
        message = nil
        isSaving = true
        Task {
            message = await onPick(picked)
            isSaving = false
        }
    }
}

extension ShareFolderView where Header == EmptyView {
    init(
        title: String,
        line: String,
        skipLabel: String,
        onPick: @escaping @MainActor (PickedItem) async -> String?,
        onSkip: @escaping () -> Void
    ) {
        self.init(title: title, line: line, skipLabel: skipLabel, onPick: onPick, onSkip: onSkip, header: { EmptyView() })
    }
}
