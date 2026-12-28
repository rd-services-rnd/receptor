import SwiftUI
import UniformTypeIdentifiers

struct FolderPickButtons: View {
    private enum Pick {
        case folder
        case file

        var types: [UTType] {
            switch self {
            case .folder: [.folder]
            case .file: [.item]
            }
        }
    }

    let isDisabled: Bool
    let onPick: (URL) -> Void
    let onFailure: () -> Void
    @State private var pick: Pick = .folder
    @State private var isPickerShown = false

    var body: some View {
        VStack(spacing: Dimens.labelGap) {
            Button("Choose folder") { show(.folder) }
                .buttonStyle(CapsuleButtonStyle(kind: .ink))
                .accessibilityIdentifier(ScreenIds.shareFolderChoose)
            Button("Pick one file") { show(.file) }
                .buttonStyle(CapsuleButtonStyle(kind: .tonal))
                .accessibilityIdentifier(ScreenIds.shareFolderPickFile)
        }
        .disabled(isDisabled)
        .fileImporter(isPresented: $isPickerShown, allowedContentTypes: pick.types) { result in
            switch result {
            case .success(let url):
                onPick(url)
            case .failure:
                AppLog.record(.pickFailed)
                onFailure()
            }
        }
    }

    private func show(_ next: Pick) {
        pick = next
        isPickerShown = true
    }
}
