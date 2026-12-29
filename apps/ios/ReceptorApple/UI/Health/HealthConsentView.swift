import ReceptorCore
import SwiftUI

struct HealthConsentView: View {
    @Environment(OwnerModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State var choices: AgentChoices
    @State private var isAsking = false
    @State private var message: String?

    var body: some View {
        HealthConsentPage(nextLine: HealthCopy.afterConsent, message: message) {
            if !model.agents.isEmpty {
                Text(ShareText.chooseAgents)
                    .font(ReceptorType.body)
                AgentChoiceCard(ability: .health, choices: $choices)
                    .disabled(isAsking)
            }
        } answers: {
            answers
        }
        .sheetFitsContent()
        .interactiveDismissDisabled(isAsking)
        .screenId(ScreenIds.healthConsent)
    }

    @ViewBuilder
    private var answers: some View {
        Button(action: agree) {
            ProofLabel(verb: HealthCopy.accept, biometry: model.biometry)
        }
        .buttonStyle(CapsuleButtonStyle(kind: .ink))
        .disabled(isAsking)
        .accessibilityIdentifier(ScreenIds.healthContinue)
        Button(HealthCopy.decline) { dismiss() }
            .buttonStyle(CapsuleButtonStyle(kind: .outline))
            .disabled(isAsking)
            .accessibilityIdentifier(ScreenIds.healthNotNow)
    }

    private func agree() {
        message = nil
        isAsking = true
        Task {
            let proof = await model.agreeToHealth(with: choices)
            isAsking = false
            guard proof == .proven else {
                message = ProofMessage.find(proof, biometry: model.biometry)
                return
            }
            dismiss()
        }
    }
}
