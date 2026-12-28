import ReceptorCore
import SwiftUI

struct ActivityFeed: View {
    @Environment(OwnerModel.self) private var model
    let entries: [AuditEntry]
    var selectedSeq: Int64?
    var isFromOneAgent = false

    var body: some View {
        ForEach(ActivityDay.build(entries, now: Date())) { day in
            Section {
                ForEach(day.entries, id: \.seq) { entry in
                    NavigationLink(value: ActivityRoute(seq: entry.seq)) {
                        ActivityRow(
                            line: ActivityLine.build(entry, agentName: model.findAgentName(actor: entry.actor)),
                            time: TimeText.buildClock(entry.ts),
                            isWhoShown: !isFromOneAgent
                        )
                    }
                    .selectableRowBackground(isSelected: entry.seq == selectedSeq)
                }
            } header: {
                SectionTitle(title: day.title)
            }
        }
    }
}
