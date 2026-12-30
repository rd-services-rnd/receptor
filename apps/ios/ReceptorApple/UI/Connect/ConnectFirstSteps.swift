import ReceptorCore
import SwiftUI

struct ConnectFirstSteps: View {
    let app: ConnectApp
    let url: String
    let link: ConnectLink?

    var body: some View {
        let steps = link?.steps ?? app.buildSteps()
        NumberedSteps(lines: steps.beforeValue, isNumbered: steps.isNumbered)
        if link == nil {
            ConnectValue(
                value: app.buildValue(address: url),
                copyTitle: app == .claudeCode ? "Copy command" : AddressText.copyAddress,
                copyKind: app.buildAddLink(address: url) == nil ? .ink : .outline,
                site: app.siteLink
            )
        } else {
            ConnectValue(value: url)
        }
        NumberedSteps(lines: steps.afterValue, isNumbered: steps.isNumbered, firstNumber: steps.beforeValue.count + 1)
    }
}

struct ConnectValue: View {
    @Environment(\.openURL) private var openURL
    let value: String
    var copyTitle: String?
    var copyKind = CapsuleKind.outline
    var site: ConnectLink?

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.itemGap) {
            CodeText(value: value)
                .accessibilityIdentifier(ScreenIds.connectAddress)
            if let copyTitle, let site {
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: Dimens.itemGap) { copyAndOpen(copyTitle, site) }
                    VStack(alignment: .leading, spacing: Dimens.itemGap) { copyAndOpen(copyTitle, site) }
                }
            } else if let copyTitle {
                CopyButton(value: value, title: copyTitle, capsule: copyKind)
            }
        }
        .padding(.vertical, Dimens.labelGap)
        .listRowSeparator(.hidden, edges: .top)
        .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
    }

    @ViewBuilder
    private func copyAndOpen(_ copyTitle: String, _ site: ConnectLink) -> some View {
        CopyButton(value: value, title: copyTitle)
        Button(site.title) { openURL(site.url) }
            .buttonStyle(PillButtonStyle())
            .accessibilityIdentifier(ScreenIds.connectOpenSite)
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
