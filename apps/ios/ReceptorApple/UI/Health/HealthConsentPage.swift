import SwiftUI

struct HealthConsentPage<AgentChoice: View, Answers: View>: View {
    let nextLine: String
    var message: String?
    @ViewBuilder let agentChoice: () -> AgentChoice
    @ViewBuilder let answers: () -> Answers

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
                HealthPoints()
                agentChoice()
                HealthCare(nextLine: nextLine)
                if let message {
                    ProofErrorRow(message: message)
                }
                PageActionsAtLargeText { answers() }
            }
            .foregroundStyle(ReceptorPalette.text)
            .padding(Dimens.inset)
            .padding(.top, Dimens.section)
            .frame(maxWidth: Dimens.readableWidth, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
        .background(ReceptorPalette.bg)
        .moreBelow()
        .actionsAtStandardText { answers() }
    }
}

struct HealthPoints: View {
    var body: some View {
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
    }
}

struct HealthCare: View {
    let nextLine: String

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.labelGap) {
            Text(HealthCopy.care)
            Text(nextLine)
        }
        .font(ReceptorType.body)
    }
}
