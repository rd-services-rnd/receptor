import ReceptorCore
import SwiftUI

struct ActivityItemSection: View {
    @Environment(\.openURL) private var openURL
    let item: ActivityItem
    let reading: ActivityItemReading?
    let onOpen: (ActivityItemOpening) -> Void

    var body: some View {
        Section {
            switch reading {
            case nil:
                ProgressView()
            case .openable(let facts):
                openable(facts)
            case .facts(let rows):
                ForEach(Array(rows.enumerated()), id: \.offset) { _, row in
                    factRow(row)
                }
            case .downloading:
                HStack(spacing: Dimens.itemGap) {
                    ProgressView()
                    Text(ActivityItemText.downloading)
                }
            case .missing(let name):
                TwoLineText(title: name ?? ActivityItemText.missing, detail: name == nil ? nil : ActivityItemText.missing)
            case .unreadable(let name):
                TwoLineText(title: name ?? ActivityItemText.unreadable, detail: name == nil ? nil : ActivityItemText.unreadable)
            case .accessOff(let ability):
                settingsRows(ActivityItemText.buildAccessOff(ability))
            case .notChosen(let ability):
                settingsRows(ActivityItemText.buildNotChosen(ability))
            }
        } header: {
            SectionTitle(title: ActivityItemText.buildSectionTitle(item))
        }
    }

    @ViewBuilder
    private func openable(_ facts: ActivityItemFacts) -> some View {
        if let picture = facts.picture.flatMap(UIImage.init(data:)) {
            Button { onOpen(facts.opening) } label: {
                Image(uiImage: picture)
                    .resizable()
                    .scaledToFit()
                    .frame(maxWidth: .infinity, maxHeight: Dimens.itemPicture)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(facts.title)
            .listRowInsets(EdgeInsets())
        }
        ChevronButton { onOpen(facts.opening) } label: {
            IconRow(symbolName: facts.symbolName, title: facts.title, detail: facts.detail)
        }
        .accessibilityIdentifier(ScreenIds.activityItem)
        if let note = facts.note {
            Text(note)
                .font(ReceptorType.second)
                .foregroundStyle(ReceptorPalette.text2)
        }
    }

    @ViewBuilder
    private func factRow(_ row: ChangeRow) -> some View {
        if case .fact(let label, let value) = row {
            LabeledContent(label, value: value)
        }
    }

    @ViewBuilder
    private func settingsRows(_ message: String) -> some View {
        Text(message)
        Button("Open Settings") { SystemSettings.open(.app, with: openURL) }
            .accessibilityIdentifier(ScreenIds.accessOpenSettings)
    }
}
