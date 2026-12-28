import ReceptorCore
import SwiftUI

struct WelcomeReviewView: View {
    private let title = "Share these?"
    @Environment(OwnerModel.self) private var model
    @Environment(SharedFilesModel.self) private var sharedFiles
    @Binding var chosen: Set<IosAbility>
    @Binding var picked: PickedItem?
    @State private var message: String?
    @State private var isAsking = false

    var body: some View {
        List {
            Section {
                ScreenHeading(title: title).bareRow()
            }
            Section {
                ForEach(AbilityGroup.sort(chosen), id: \.self) { ability in
                    IconRow(symbolName: ability.symbolName, title: ability.label)
                }
            } header: {
                SectionTitle(title: "On this \(DeviceWord.noun)")
            } footer: {
                Text("Agents still need you to share each ability with them.")
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.text2)
            }
            if let sharedItem {
                Section {
                    IconRow(symbolName: sharedItem.isFolder ? "folder" : "doc", title: ShownText.clean(sharedItem.name))
                } header: {
                    SectionTitle(title: "Folders and files")
                } footer: {
                    Text("You choose which agents can read it.")
                        .font(ReceptorType.second)
                        .foregroundStyle(ReceptorPalette.text2)
                }
            }
            if let message {
                Section {
                    ProofErrorRow(message: message)
                }
            }
        }
        .receptorList(startsWith: .bareRow)
        .titledByHeading(title)
        .safeAreaInset(edge: .bottom) {
            BottomActions {
                Button(action: share) {
                    ProofLabel(verb: "Share", biometry: model.biometry)
                }
                .buttonStyle(CapsuleButtonStyle(kind: .ink))
                .disabled(isAsking)
                .accessibilityIdentifier(ScreenIds.welcomeShare)
            }
        }
        .screenId(ScreenIds.welcomeSharing)
    }

    private var sharedItem: PickedItem? {
        chosen.contains(.files) ? picked : nil
    }

    private func share() {
        message = nil
        isAsking = true
        Task {
            let proof = await model.finishWelcome(abilities: chosen)
            if proof == .proven, let sharedItem {
                sharedFiles.add(sharedItem)
            }
            message = ProofMessage.find(proof, biometry: model.biometry)
            isAsking = false
        }
    }
}
