import ReceptorCore
import SwiftUI

struct SetupWaiting: Equatable {
    fileprivate static let topId = "setup.waiting"
    let pending: PendingAuthorization
    let isCancelOffered: Bool
}

private extension EnvironmentValues {
    @Entry var setupWaiting: SetupWaiting?
}

struct SetupWaitingCard: View {
    @Environment(\.setupWaiting) private var waiting

    var body: some View {
        if let waiting {
            WaitingSignInCard(pending: waiting.pending, isCancelOffered: waiting.isCancelOffered)
                .id(SetupWaiting.topId)
        }
    }
}

struct SetupWaitingSection: View {
    @Environment(\.setupWaiting) private var waiting

    var body: some View {
        if let waiting {
            Section {
                WaitingSignInCard(pending: waiting.pending, isCancelOffered: waiting.isCancelOffered)
                    .bareRow()
                    .id(SetupWaiting.topId)
            }
        }
    }
}

struct SetupCheckingView: View {
    let app: ConnectApp

    var body: some View {
        ScrollView {
            VStack(spacing: Dimens.section) {
                SetupWaitingCard()
                ProgressView("Checking \(app.label)…")
            }
            .padding(Dimens.inset)
            .frame(maxWidth: Dimens.readableWidth)
            .frame(maxWidth: .infinity)
        }
        .defaultScrollAnchor(.center, for: .alignment)
        .scrollBounceBehavior(.basedOnSize)
        .background(ReceptorPalette.bg)
    }
}

extension View {
    func startsWithWaiting(_ waiting: SetupWaiting?, ending: SetupEnding?) -> some View {
        ScrollViewReader { scroll in
            environment(\.setupWaiting, waiting)
                .onChange(of: waiting?.pending.id) { _, id in
                    if id != nil { scroll.scrollTo(SetupWaiting.topId, anchor: .stoppedByTopEdge) }
                }
                .onChange(of: ending) { _, ending in
                    if ending != nil { scroll.scrollTo(SetupRequestSection.endingId, anchor: .stoppedByTopEdge) }
                }
        }
    }
}
