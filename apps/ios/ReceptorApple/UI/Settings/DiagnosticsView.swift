import ReceptorCore
import SwiftUI

struct DiagnosticsView: View {
    @State private var loaded = false
    @State private var clearing = false
    @State private var notice: String?
    @State private var rows: [HistoryRow] = []
    @Environment(OwnerModel.self) private var owner
    @Environment(\.scenePhase) private var phase

    var body: some View {
        List {
            ShareReportButton(isEnabled: !rows.isEmpty && !clearing, notice: $notice)
            Button(DiagnosticsText.clear, role: .destructive) {
                clearing = true
                Task { await clearHistory() }
            }
            .disabled(rows.isEmpty || clearing)
            if let notice { Text(notice) }
            Section {
                if loaded && rows.isEmpty { Text(DiagnosticsText.empty) }
                ForEach(rows.reversed()) { HistoryRowView(row: $0) }
            } header: {
                SectionTitle(title: DiagnosticsText.history)
            }
        }
        .receptorList()
        .navigationTitle(DiagnosticsText.title)
        .toolbarTitleDisplayMode(.inline)
        .task(id: phase) {
            while phase == .active && !Task.isCancelled {
                let latest = await ConnectionLog.shared.journal.listRows()
                loaded = true
                if !clearing && rows != latest {
                    rows = latest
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
        if result == .cleared { rows = [] }
        notice = ClearHistory.notice(result)
    }
}
