import ReceptorCore
import SwiftUI
import UIKit

struct ShareReportButton: View {
    let isEnabled: Bool
    @Binding var notice: String?
    @State private var isMaking = false
    @State private var shared: ReportFile?

    var body: some View {
        Button {
            notice = nil
            isMaking = true
        } label: {
            HStack {
                Text(DiagnosticsText.share)
                if isMaking {
                    Spacer(minLength: Dimens.labelGap)
                    ProgressView()
                        .accessibilityLabel(DiagnosticsText.making)
                }
            }
        }
        .disabled(!isEnabled || isMaking)
        .task(id: isMaking) {
            guard isMaking else { return }
            await makeReport()
            isMaking = false
        }
        .popover(item: $shared) { file in
            ShareSheet(url: file.url) { shared = nil }
                .presentationDetents([.medium, .large])
        }
        .onChange(of: shared) { old, _ in
            if let old { SharedReports.delete(old) }
        }
        .onHomeOpening { shared = nil }
    }

    private func makeReport() async {
        let events = await ConnectionLog.shared.journal.snapshot()
        guard let file = await SharedReports.create(events) else {
            notice = DiagnosticsText.shareFailed
            return
        }
        if Task.isCancelled {
            SharedReports.delete(file)
        } else {
            shared = file
        }
    }
}

private struct ShareSheet: UIViewControllerRepresentable {
    let url: URL
    let onDone: () -> Void

    func makeUIViewController(context: Context) -> UIActivityViewController {
        let sheet = UIActivityViewController(activityItems: [url], applicationActivities: nil)
        sheet.completionWithItemsHandler = { _, isCompleted, _, _ in
            if isCompleted { onDone() }
        }
        return sheet
    }

    func updateUIViewController(_ sheet: UIActivityViewController, context: Context) {}
}
