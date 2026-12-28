import QuickLook
import ReceptorCore
import SwiftUI

struct ActivityDetailView: View {
    private static let refreshInterval = Duration.seconds(2)

    private struct LoadKey: Hashable {
        let seq: Int64
        let newestSeq: Int64?
        let isActive: Bool
    }

    @Environment(OwnerModel.self) private var model
    @Environment(ActivityItemsModel.self) private var items
    @Environment(\.scenePhase) private var phase
    let seq: Int64
    @State private var entryItems: ActivityEntryItems?
    @State private var readings: [ActivityItemReading] = []
    @State private var nowMs = TimeText.nowMs()
    @State private var preview: ActivityPreview?
    @State private var previewUrl: URL?
    @State private var page: ActivityItemPageRoute?

    var body: some View {
        if let entry = model.activity.first(where: { $0.seq == seq }) {
            content(entry)
                .task(id: LoadKey(seq: seq, newestSeq: model.activity.first?.seq, isActive: phase == .active)) {
                    await keepLoaded()
                }
                .quickLookPreview($previewUrl)
                .onChange(of: previewUrl) {
                    if previewUrl == nil {
                        preview?.access?.end()
                        preview = nil
                    }
                }
                .sheet(item: $page) { ActivityItemPage(route: $0) }
        } else {
            ContentUnavailableView(
                "This entry isn’t in recent Activity",
                systemImage: "clock"
            )
            .background(ReceptorPalette.bg)
        }
    }

    private func content(_ entry: AuditEntry) -> some View {
        let line = ActivityLine.build(entry, agentName: model.findAgentName(actor: entry.actor))
        let isCommand = entry.action == OwnerAuditAction.cmd.key
        return List {
            Section {
                Text(line.title)
                    .font(ReceptorType.title)
                    .foregroundStyle(ReceptorPalette.text)
                    .accessibilityAddTraits(.isHeader)
                    .bareRow()
            }
            Section {
                LabeledContent("Who", value: line.who)
                LabeledContent("When", value: TimeText.buildFull(entry.ts))
                LabeledContent("Outcome", value: line.outcomeNote ?? ActivityOutcome.toNote(AuditLog.okOutcome))
            }
            if let entryItems {
                itemSections(entryItems)
            }
            if !line.detail.isEmpty {
                Section {
                    CodeText(value: line.detail)
                        .listRowBackground(ReceptorPalette.surface)
                } header: {
                    SectionTitle(title: isCommand ? "Command" : "Details")
                }
            }
        }
        .receptorList(startsWith: .bareRow)
        .navigationTitle("Entry")
        .toolbarTitleDisplayMode(.inline)
        .screenId(ScreenIds.activityDetail)
    }

    @ViewBuilder
    private func itemSections(_ entry: ActivityEntryItems) -> some View {
        ForEach(Array(entry.items.enumerated()), id: \.offset) { index, item in
            ActivityItemSection(item: item, reading: readings.indices.contains(index) ? readings[index] : nil) { opening in
                open(opening, connectionId: entry.connectionId)
            }
        }
        if let link = entry.link {
            ActivityLinkSection(link: link, isSharedVersionGone: isSharedVersionGone(entry), nowMs: nowMs)
        }
    }

    private func isSharedVersionGone(_ entry: ActivityEntryItems) -> Bool {
        zip(entry.items, readings).contains { item, reading in
            item.isServedFromItsPlace && reading.isSharedVersionGone
        }
    }

    private func keepLoaded() async {
        guard phase == .active else {
            return
        }
        var isWaiting = true
        var isFirst = true
        while isWaiting, !Task.isCancelled {
            nowMs = items.owner.clock.nowMs()
            let entry = items.findEntry(seq: seq)
            entryItems = entry
            guard let entry else {
                return
            }
            if isFirst || readings.contains(.downloading) {
                readings = await items.listReadings(entry)
                isFirst = false
            }
            let isWorking = entry.link.map { items.findState($0, nowMs: nowMs) == .working } ?? false
            isWaiting = isWorking || readings.contains(.downloading)
            if isWaiting {
                try? await Task.sleep(for: Self.refreshInterval)
            }
        }
    }

    private func open(_ opening: ActivityItemOpening, connectionId: String) {
        switch opening {
        case .contact(let id): page = .contact(id: id)
        case .event(let target): page = .event(target)
        case .file, .photo:
            Task {
                guard let opened = await items.openPreview(opening, connectionId: connectionId) else {
                    if let entryItems {
                        readings = await items.listReadings(entryItems)
                    }
                    return
                }
                preview = opened
                previewUrl = opened.url
            }
        }
    }
}
