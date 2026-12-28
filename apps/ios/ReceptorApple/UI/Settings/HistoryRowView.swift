import ReceptorCore
import SwiftUI

struct HistoryRowView: View {
    let row: HistoryRow

    var body: some View {
        DisclosureGroup {
            HistoryDetail(event: row.event)
        } label: {
            HistoryRowLabel(item: row.event)
        }
        .disclosureGroupStyle(.openingRow)
    }
}

private struct HistoryDetail: View {
    let event: ConnectionEvent

    var body: some View {
        ScrollView(.horizontal) {
            Text(text)
                .font(ReceptorType.second.monospaced())
                .lineLimit(1)
        }
    }

    private var text: String {
        do {
            return try DiagnosticsText.line(event)
        } catch {
            AppLog.record(.reportEncodingFailed)
            return ""
        }
    }
}
