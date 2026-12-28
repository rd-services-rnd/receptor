import ReceptorCore
import SwiftUI

struct ConnectFirstSteps: View {
    let app: ConnectApp
    let url: String

    var body: some View {
        let steps = app.steps
        NumberedSteps(lines: steps.beforeValue, isNumbered: isNumbered)
        ConnectValue(
            value: app.buildValue(address: url),
            copyTitle: app == .claudeCode ? "Copy command" : AddressText.copyAddress,
            copyKind: app.buildAddLink(address: url) == nil ? .ink : .outline
        )
        NumberedSteps(lines: steps.afterValue, isNumbered: isNumbered, firstNumber: steps.beforeValue.count + 1)
    }

    private var isNumbered: Bool {
        app.steps.beforeValue.count + app.steps.afterValue.count > 1
    }
}

struct ConnectValue: View {
    let value: String
    let copyTitle: String
    let copyKind: CapsuleKind

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.itemGap) {
            CodeText(value: value)
                .accessibilityIdentifier(ScreenIds.connectAddress)
            CopyButton(value: value, title: copyTitle, capsule: copyKind)
        }
        .padding(.vertical, Dimens.labelGap)
        .listRowSeparator(.hidden, edges: .top)
        .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
    }
}

struct NumberedSteps: View {
    let lines: [String]
    let isNumbered: Bool
    var firstNumber = 1

    var body: some View {
        ForEach(Array(lines.enumerated()), id: \.offset) { index, line in
            HStack(alignment: .firstTextBaseline, spacing: Dimens.itemGap) {
                if isNumbered {
                    Text(String(firstNumber + index)).monospacedDigit().foregroundStyle(ReceptorPalette.text2)
                }
                Text(line)
            }
            .font(ReceptorType.body)
        }
    }
}
