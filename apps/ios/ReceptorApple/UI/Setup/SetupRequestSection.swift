import ReceptorCore
import SwiftUI

struct SetupRequestSection: View {
    static let endingId = "setup.ending"
    let attempt: SetupAttempt
    let place: SetupEndingPlace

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
                        title: SetupEndingText.buildTitle(ending, of: request, device: DeviceWord.model, at: place),
                        detail: SetupEndingText.buildLine(of: request, at: place)
                    )
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier(ScreenIds.connectEnded)
                    .id(Self.endingId)
                }
            }
        }
    }

    private func waitingRow(_ request: SetupRequest) -> some View {
        Section {
            MarkBeside {
                ProgressView()
            } content: {
                TwoLineText(title: "Waiting for \(request.name)", detail: buildFinishLine(request))
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier(ScreenIds.connectWaiting)
        }
    }

    private func buildFinishLine(_ request: SetupRequest) -> String? {
        request.addsThisPhone ? nil : request.app.buildFinishLine(isOnComputer: attempt.isOnComputer, agentName: request.name)
    }
}
