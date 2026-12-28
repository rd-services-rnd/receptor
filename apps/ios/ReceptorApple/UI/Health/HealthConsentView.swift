import ReceptorCore
import SwiftUI

struct HealthConsentView: View {
    @Environment(OwnerModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State var choices: AgentChoices
    @State private var isAsking = false
    @State private var message: String?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Dimens.section) {
                VStack(alignment: .leading, spacing: Dimens.labelGap) {
                    Text(HealthCopy.consentTitle)
                        .font(ReceptorType.screenTitle)
                        .accessibilityAddTraits(.isHeader)
                    Text(HealthCopy.consentIntro)
                        .font(ReceptorType.body)
                }
                ForEach(HealthCopy.points) { point in
                    IconBeside(symbolName: point.symbolName, alignment: .top) {
                        VStack(alignment: .leading, spacing: Dimens.unit) {
                            Text(point.title)
                                .font(ReceptorType.rowTitle)
                            Text(point.text)
                                .font(ReceptorType.body)
                                .foregroundStyle(ReceptorPalette.text2)
                        }
                    }
                    .accessibilityElement(children: .combine)
                }
                if !model.agents.isEmpty {
                    Text(ShareText.chooseAgents)
                        .font(ReceptorType.body)
                    AgentChoiceCard(ability: .health, choices: $choices)
                        .disabled(isAsking)
                }
                VStack(alignment: .leading, spacing: Dimens.labelGap) {
                    Text(HealthCopy.care)
                    Text(HealthCopy.afterConsent)
                }
                .font(ReceptorType.body)
                if let message {
                    ProofErrorRow(message: message)
                }
            }
            .foregroundStyle(ReceptorPalette.text)
            .padding(Dimens.inset)
            .padding(.top, Dimens.section)
            .frame(maxWidth: Dimens.readableWidth, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
        .background(ReceptorPalette.bg)
        .moreBelow()
        .safeAreaInset(edge: .bottom, spacing: 0) { answers }
        .sheetFitsContent()
        .interactiveDismissDisabled(isAsking)
        .screenId(ScreenIds.healthConsent)
    }

    private var answers: some View {
        BottomActions {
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
