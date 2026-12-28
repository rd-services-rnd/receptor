import ReceptorCore
import SwiftUI

struct ShareAbilitySheet: View {
    @Environment(OwnerModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @Environment(\.rootLayout) private var layout
    let ability: IosAbility
    @State var choices: AgentChoices
    @State private var message: String?
    @State private var isAsking = false
    @State private var contentPt: CGFloat?

    var body: some View {
        CardScreen {
            Text(ShareText.buildTitle(ability))
                .font(ReceptorType.sectionTitle)
                .frame(maxWidth: .infinity)
                .multilineTextAlignment(.center)
                .accessibilityAddTraits(.isHeader)
            Text(model.agents.isEmpty ? ShareText.noAgents : ShareText.chooseAgents)
                .font(ReceptorType.body)
            if !model.agents.isEmpty {
                AgentChoiceCard(ability: ability, choices: $choices)
                    .disabled(isAsking)
            }
            if let message {
                Card {
                    ProofErrorRow(message: message).cardRow()
                }
            }
        }
        .foregroundStyle(ReceptorPalette.text)
        .safeAreaInset(edge: .bottom, spacing: 0) {
            BottomActions {
                Button(action: share) {
                    ProofLabel(verb: "Share", biometry: model.biometry)
                }
                .buttonStyle(CapsuleButtonStyle(kind: .ink))
                .disabled(isAsking)
                .accessibilityIdentifier(ScreenIds.shareConfirm)
                Button("Cancel") { dismiss() }
                    .buttonStyle(QuietButtonStyle())
                    .disabled(isAsking)
                    .accessibilityIdentifier(ScreenIds.shareCancel)
            }
        }
        .onScrollGeometryChange(for: CGFloat.self) { geometry in
            geometry.contentSize.height + geometry.contentInsets.top + geometry.contentInsets.bottom
        } action: { _, heightPt in
            contentPt = heightPt
        }
        .presentationDetents(layout == .sidebar ? [.large] : [contentPt.map { .height($0) } ?? .medium])
        .sheetFitsContent()
        .interactiveDismissDisabled(isAsking)
        .screenId(ScreenIds.shareAbility)
    }

    private func share() {
        message = nil
        isAsking = true
        Task {
            let proof = await model.shareAbility(ability, with: choices)
            isAsking = false
            guard proof == .proven || proof == .refusedByIos else {
                message = ProofMessage.find(proof, biometry: model.biometry)
                return
            }
            dismiss()
        }
    }
}
