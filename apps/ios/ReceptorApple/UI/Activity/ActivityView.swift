import ReceptorCore
import SwiftUI

struct ActivityView: View {
    @Environment(OwnerModel.self) private var model
    @Binding var selection: ActivityRoute?
    @State private var filter: ActivityFilter = .all
    @State private var who: ActivityWho = .everyone

    var body: some View {
        let entries = model.activity.filter { filter.isShown($0) && who.isShown($0) }
        List(selection: $selection) {
            Section {
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: Dimens.itemGap) { filterPicker; whoMenu }
                    VStack(alignment: .leading, spacing: Dimens.itemGap) { filterPicker; whoMenu }
                }
                .tint(ReceptorPalette.text)
                .bareRow()
            }
            if entries.isEmpty {
                Text(emptyLine)
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text2)
            }
            ActivityFeed(entries: entries, selectedSeq: selection?.seq)
        }
        .receptorSelectableList(startsWith: .bareRow)
        .tabTitle(.activity)
        .onAppear { model.refresh() }
        .screenId(ScreenIds.activity)
    }

    private var emptyLine: String {
        filter == .all && who == .everyone
            ? EmptyText.noActivity
            : "Nothing matches this filter."
    }

    private var filterPicker: some View {
        Picker("Show", selection: $filter) {
            ForEach(ActivityFilter.allCases) { Text($0.label).tag($0) }
        }
        .pickerStyle(.segmented)
        .accessibilityIdentifier(ScreenIds.activityFilter)
    }

    private var whoMenu: some View {
        Menu {
            Picker("Who", selection: $who) {
                Text("Everyone").tag(ActivityWho.everyone)
                Text(ActivityLine.youName).tag(ActivityWho.you)
                ForEach(model.agents) { agent in
                    Text(agent.name).tag(ActivityWho.agent(agent.id))
                }
            }
        } label: {
            Label(whoLabel, systemImage: "chevron.down")
                .labelStyle(PillLabelStyle(isIconTrailing: true))
        }
        .menuStyle(.button)
        .buttonStyle(PillButtonStyle())
        .fixedSize()
        .accessibilityIdentifier(ScreenIds.activityWho)
    }

    private var whoLabel: String {
        switch who {
        case .everyone: "Who"
        case .you: ActivityLine.youName
        case .agent(let id): model.findAgent(id)?.name ?? ActivityLine.goneAgentName
        }
    }
}
