import ReceptorCore
import SwiftUI

enum SharedItemsPage: Identifiable {
    case add
    case item(String)

    var id: String {
        switch self {
        case .add: ScreenIds.sharedItemAdd
        case .item(let id): ScreenIds.sharedItemRow(id)
        }
    }
}

struct SharedItemsSheet: View {
    @Environment(OwnerModel.self) private var model
    @Environment(SharedFilesModel.self) private var sharedFiles
    let page: SharedItemsPage
    let show: (SharedItemsPage?) -> Void

    var body: some View {
        NavigationStack {
            switch page {
            case .add:
                ShareFolderView(
                    title: "Add a folder",
                    line: ShareFolderText.agentsCanRead,
                    skipLabel: "Cancel",
                    onPick: add,
                    onSkip: { show(nil) }
                )
            case .item(let id):
                SharedItemView(itemId: id)
            }
        }
        .tint(ReceptorPalette.text)
    }

    private func add(_ picked: PickedItem) async -> String? {
        guard let item = sharedFiles.add(picked) else {
            return ProofMessage.find(.notProven(.failed), biometry: model.biometry)
        }
        show(.item(item.id))
        return nil
    }
}
