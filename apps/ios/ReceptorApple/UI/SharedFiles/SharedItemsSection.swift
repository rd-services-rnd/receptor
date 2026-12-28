import ReceptorCore
import SwiftUI

struct SharedItemsSection: View {
    @Environment(OwnerModel.self) private var model
    @Environment(SharedFilesModel.self) private var sharedFiles
    let show: (SharedItemsPage) -> Void

    var body: some View {
        Section {
            ForEach(sharedFiles.items) { item in
                ChevronButton(action: { show(.item(item.id)) }) {
                    IconRow(symbolName: item.symbolName, title: item.name, detail: buildDetail(item))
                }
                .accessibilityIdentifier(ScreenIds.sharedItemRow(item.id))
            }
            Button { show(.add) } label: {
                IconRow(symbolName: "plus", title: "Add a folder")
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier(ScreenIds.sharedItemAdd)
        } header: {
            SectionTitle(title: "Folders and files")
        }
    }

    private func buildDetail(_ item: SharedItem) -> String {
        let names = model.agents.filter { item.isShared(with: $0.id) }.map(\.name)
        return names.isEmpty ? ShareFolderText.notSharedWithAgent : NameList.build(names)
    }
}

extension SharedItem {
    var symbolName: String {
        isFolder ? "folder" : "doc"
    }
}
