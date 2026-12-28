import Foundation
import ReceptorCore
import SwiftUI

struct SignInMatchView: View {
    let pending: PendingAuthorization
    let onMatch: () -> Void
    let onMismatch: () -> Void
    let onDecline: () -> Void

    var body: some View {
        CardScreen {
            VStack(alignment: .leading, spacing: Dimens.labelGap) {
                Text("Which number does the sign-in page show?")
                    .font(ReceptorType.question)
                    .accessibilityAddTraits(.isHeader)
                Text("Connect only if you started this sign-in.")
                    .font(ReceptorType.body)
            }
            .foregroundStyle(ReceptorPalette.text)
            .cardTextInset()
            MatchChoices(choices: pending.match.choices, onChoose: choose)
            VStack(alignment: .leading, spacing: Dimens.labelGap) {
                SectionTitle(title: "Sign-in details").cardTextInset()
                Card {
                    if let phone = pending.facts.phoneName {
                        LabeledContent(DeviceWord.label, value: phone).cardRow()
                        Divider()
                    }
                    LabeledContent("App", value: pending.facts.clientName).cardRow()
                    if let returnsTo = pending.facts.returnsTo {
                        Divider()
                        LabeledContent("Returns to", value: returnsTo).cardRow()
                    }
                    if let cameThrough {
                        Divider()
                        LabeledContent("Came through", value: cameThrough).cardRow()
                    }
                }
                .labeledContentStyle(CardFactStyle())
            }
            PageActionsAtLargeText { actions }
        }
        .navigationTitle(pending.facts.title)
        .actionsAtStandardText { actions }
        .screenId(ScreenIds.signInMatch)
    }

    private var actions: some View {
        Button("Don’t connect", action: onDecline)
            .buttonStyle(CapsuleButtonStyle(kind: .outline))
            .accessibilityIdentifier(ScreenIds.signInDecline)
    }

    private var cameThrough: String? {
        switch pending.path {
        case .thisPhone: nil
        case .receptorAddress: AddressText.title
        case .tailnet: "Your private network"
        case .unknown: nil
        }
    }

    private func choose(_ choice: String) {
        if pending.match.isAnswer(choice) {
            onMatch()
        } else {
            onMismatch()
        }
    }
}
