import ReceptorCore
import SwiftUI

struct WelcomeReviewView: View {
    private let title = "Share these?"
    @Environment(OwnerModel.self) private var model
    @Environment(SharedFilesModel.self) private var sharedFiles
    @Binding var choices: WelcomeChoices
    @Binding var picked: PickedItem?
    @State private var message: String?
    @State private var isAsking = false

    var body: some View {
        List {
            Section {
                ScreenHeading(title: title).bareRow()
            }
            Section {
                ForEach(AbilityGroup.sort(choices.abilities), id: \.self) { ability in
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
            ListActionsAtLargeText { actions }
        }
        .receptorList(startsWith: .bareRow)
        .titledByHeading(title)
        .listActionsAtStandardText { actions }
        .screenId(ScreenIds.welcomeSharing)
    }

    @ViewBuilder
    private var actions: some View {
        if let message {
            ProofErrorRow(message: message)
                .font(ReceptorType.body)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityIdentifier(ScreenIds.welcomeProofError)
        }
        Button(action: share) {
            ProofLabel(verb: "Share", biometry: model.biometry)
        }
        .buttonStyle(CapsuleButtonStyle(kind: .ink))
        .disabled(isAsking)
        .accessibilityIdentifier(ScreenIds.welcomeShare)
    }

    private var sharedItem: PickedItem? {
        choices.abilities.contains(.files) ? picked : nil
    }

    private func share() {
        message = nil
        isAsking = true
        Task {
            let proof = await model.finishWelcome(abilities: choices.abilities, healthConsent: choices.healthConsent)
            if proof == .proven, let sharedItem {
                sharedFiles.add(sharedItem)
            }
            message = ProofMessage.find(proof, biometry: model.biometry)
            isAsking = false
        }
    }
}
