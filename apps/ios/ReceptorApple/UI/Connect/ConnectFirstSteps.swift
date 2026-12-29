import ReceptorCore
import SwiftUI

struct ConnectFirstSteps: View {
    let app: ConnectApp
    let url: String
    let link: ConnectLink?

    var body: some View {
        let steps = link?.steps ?? app.buildSteps(deviceNoun: DeviceWord.noun)
        NumberedSteps(lines: steps.beforeValue, isNumbered: steps.isNumbered)
        if link == nil {
            ConnectValue(
                value: app.buildValue(address: url),
                copyTitle: app == .claudeCode ? "Copy command" : AddressText.copyAddress,
                copyKind: app.buildAddLink(address: url) == nil ? .ink : .outline
            )
        } else {
            ConnectValue(value: url)
        }
        NumberedSteps(lines: steps.afterValue, isNumbered: steps.isNumbered, firstNumber: steps.beforeValue.count + 1)
    }
}

struct ConnectValue: View {
    let value: String
    var copyTitle: String?
    var copyKind = CapsuleKind.outline

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.itemGap) {
            CodeText(value: value)
                .accessibilityIdentifier(ScreenIds.connectAddress)
            if let copyTitle {
                CopyButton(value: value, title: copyTitle, capsule: copyKind)
            }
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
