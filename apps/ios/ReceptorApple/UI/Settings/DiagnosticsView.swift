import ReceptorCore
import SwiftUI
import UniformTypeIdentifiers
import UIKit

struct DiagnosticsView: View {
    @State private var loaded = false
    @State private var clearing = false
    @State private var notice: String?
    @State private var entries: [ConnectionEvent] = []
    @Environment(OwnerModel.self) private var owner
    @Environment(\.scenePhase) private var phase

    var body: some View {
        List {
            Button(DiagnosticsText.copy) {
                Task { await copyReport() }
            }
            .disabled(entries.isEmpty || clearing)
            Button(DiagnosticsText.clear, role: .destructive) {
                clearing = true
                Task { await clearHistory() }
            }
            .disabled(entries.isEmpty || clearing)
            if let notice { Text(notice) }
            Section {
                if loaded && entries.isEmpty { Text(DiagnosticsText.empty) }
                ForEach(entries.reversed().enumerated(), id: \.offset) { _, item in
                    DisclosureGroup {
                        ScrollView(.horizontal) {
                            Text(report([item]))
                                .font(ReceptorType.second.monospaced())
                                .lineLimit(1)
                        }
                    } label: {
                        HistoryRowLabel(item: item)
                    }
                    .disclosureGroupStyle(.openingRow)
                }
            } header: {
                SectionTitle(title: DiagnosticsText.history)
            }
        }
        .receptorList()
        .navigationTitle(DiagnosticsText.title)
        .toolbarTitleDisplayMode(.inline)
        .task(id: phase) {
            while phase == .active && !Task.isCancelled {
                let snapshot = await ConnectionLog.shared.journal.snapshot()
                loaded = true
                if !clearing && entries != snapshot {
                    entries = snapshot
                    notice = nil
                }
                try? await Task.sleep(for: .seconds(2))
            }
        }
    }

    private func clearHistory() async {
        defer { clearing = false }
        notice = nil
        let biometric = owner.biometric
        let result = await ClearHistory.run(journal: ConnectionLog.shared.journal) { reason in
            await biometric.ask(reason: reason) == .approved
        }
        if result == .cleared { entries = [] }
        notice = ClearHistory.notice(result)
    }

    private func copyReport() async {
        let snapshot = await ConnectionLog.shared.journal.snapshot()
        guard let oldest = snapshot.map(\.atMs).min() else { return }
        let expires = Date(timeIntervalSince1970: Double(oldest + ConnectionHistory.lifetimeMs) / 1000)
        let text = report(snapshot)
        guard !text.isEmpty else { return }
        UIPasteboard.general.setItems(
            [[UTType.utf8PlainText.identifier: text]],
            options: [.localOnly: true, .expirationDate: min(expires, Date().addingTimeInterval(300))]
        )
    }

    private func report(_ events: [ConnectionEvent]) -> String {
        do {
            return try DiagnosticsText.report(events)
        } catch {
            AppLog.record(.reportEncodingFailed)
            return ""
        }
    }
}
