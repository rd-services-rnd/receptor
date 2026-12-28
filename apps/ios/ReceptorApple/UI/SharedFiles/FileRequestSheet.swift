import ReceptorCore
import SwiftUI

struct FileRequestSheet: View {
    @Environment(OwnerModel.self) private var model
    @Environment(SharedFilesModel.self) private var sharedFiles
    @Environment(\.dismiss) private var dismiss
    let requestId: String

    var body: some View {
        Group {
            if let request = sharedFiles.findRequest(requestId), let agent = model.findAgent(request.connectionId) {
                ShareFolderView(
                    title: ShareFolderText.title,
                    line: ShareFolderText.buildCanRead(agent.name),
                    skipLabel: "Don’t share",
                    onPick: { picked in await share(picked, for: request) },
                    onSkip: { decline(request) },
                    header: { AgentWordsSection(agentName: agent.name, words: request.words) }
                )
            } else {
                ended
            }
        }
        .tint(ReceptorPalette.text)
        .presentationDetents([.large])
        .sheetFitsContent()
    }

    private var ended: some View {
        EndedPage(
            symbolName: "clock",
            title: "This request has ended",
            closeId: ScreenIds.shareFolderEnded
        ) { dismiss() }
    }

    private func share(_ picked: PickedItem, for request: FileRequest) async -> String? {
        let proof = await sharedFiles.share(picked, for: request)
        guard proof == .proven else {
            return ProofMessage.find(proof, biometry: model.biometry)
        }
        dismiss()
        return nil
    }

    private func decline(_ request: FileRequest) {
        sharedFiles.decline(request)
        dismiss()
    }
}

struct AgentWordsSection: View {
    let agentName: String
    let words: RequestWords

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.labelGap) {
            SectionTitle(title: "\(agentName) asked for").cardTextInset()
            Card {
                Text(verbatim: words.quoted)
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text)
                    .cardRow()
            }
        }
    }
}
