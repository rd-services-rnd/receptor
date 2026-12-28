import Foundation
import ReceptorCore
import SwiftUI

struct PhotoSearchSection: View {
    @Environment(OwnerModel.self) private var owner
    @Environment(PhotoSearchModel.self) private var photoSearch
    @State private var isClearAsked = false

    let isPhotosOnPhone: Bool

    init(isPhotosOnPhone: Bool = true) {
        self.isPhotosOnPhone = isPhotosOnPhone
    }

    var body: some View {
        Group {
            if PhotoSearchModel.shouldShowSection(
                isPhotosOnPhone: isPhotosOnPhone, settings: photoSearch.settings,
                indexSizeBytes: photoSearch.indexSizeBytes, hasPendingDeletion: photoSearch.hasPendingDeletion
            ) {
                controls
                if let message = photoSearch.errorMessage {
                    Section { ProofErrorRow(message: message) }
                }
            }
        }
        .task { await photoSearch.refresh() }
    }

    private var controls: some View {
        Section {
            switchRow(.subject, symbolName: "sparkle.magnifyingglass")
                .accessibilityIdentifier(ScreenIds.photoSearchSubject)
            switchRow(.text, symbolName: "text.viewfinder")
                .accessibilityIdentifier(ScreenIds.photoSearchText)
            Button { isClearAsked = true } label: {
                IconRow(symbolName: "trash", title: PhotoSearchCopy.clearActionTitle, detail: sizeSummary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .disabled(photoSearch.isBusy || (photoSearch.indexSizeBytes == 0 && !photoSearch.hasPendingDeletion))
            .accessibilityIdentifier(ScreenIds.photoSearchClear)
            .confirmationDialog(PhotoSearchCopy.clearConfirmTitle, isPresented: $isClearAsked, titleVisibility: .visible) {
                Button(PhotoSearchCopy.clearConfirmAction, role: .destructive) {
                    Task { await photoSearch.clearIndex() }
                }
            } message: {
                Text(PhotoSearchCopy.clearConfirmBody(formattedSize: formattedBytes, isAnyOn: photoSearch.settings.isAnyOn))
            }
        } header: {
            SectionTitle(title: PhotoSearchCopy.sectionTitle)
        } footer: {
            Text(PhotoSearchCopy.switchesFooter(isPad: DeviceWord.isPad))
                .font(ReceptorType.second)
                .foregroundStyle(ReceptorPalette.text2)
        }
        .onHomeOpening { isClearAsked = false }
    }

    private func switchRow(_ kind: PhotoSearchSwitch, symbolName: String) -> some View {
        ToggleRow(isOn: Binding(
            get: { photoSearch.settings.isOn(kind) },
            set: { isOn in
                Task { await photoSearch.setSwitch(kind, isOn: isOn, biometry: isOn ? owner.biometry : nil) }
            }
        )) {
            IconRow(symbolName: symbolName, title: kind.ownerLabel)
        }
        .disabled(photoSearch.isBusy || (!isPhotosOnPhone && !photoSearch.settings.isOn(kind)))
    }

    private var formattedBytes: String {
        ByteCountFormatter.string(fromByteCount: photoSearch.indexSizeBytes, countStyle: .file)
    }

    private var sizeSummary: String {
        photoSearch.indexSizeBytes > 0 ? PhotoSearchCopy.usedSummary(formattedBytes) : PhotoSearchCopy.emptyIndexSummary
    }
}
