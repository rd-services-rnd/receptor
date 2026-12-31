import ReceptorCore
import SwiftUI

struct SetupRequestSection: View {
    let attempt: SetupAttempt
    let startsHere: Bool

    var body: some View {
        if let request = attempt.currentRequest {
            switch request.state {
            case .open, .connected:
                EmptyView()
            case .approved:
                waitingRow(request)
            case .ended(let ending):
                Section {
                    IconRow(
                        symbolName: "exclamationmark.triangle",
                        title: SetupEndingText.buildTitle(ending, of: request, device: DeviceWord.model),
                        detail: SetupEndingText.buildLine(of: request, startsHere: startsHere)
                    )
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier(ScreenIds.connectEnded)
                }
            }
        }
    }

    private func waitingRow(_ request: SetupRequest) -> some View {
        Section {
            MarkBeside {
                ProgressView()
            } content: {
                Text("Waiting for \(request.name)")
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text)
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier(ScreenIds.connectWaiting)
        }
    }
}
