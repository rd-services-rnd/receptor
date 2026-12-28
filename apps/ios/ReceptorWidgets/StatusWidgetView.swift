import ReceptorCore
import SwiftUI
import WidgetKit

struct StatusWidgetView: View {
    let glance: StatusGlance
    let nowMs: Int64

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.stackGap) {
            HStack(spacing: Dimens.labelGap) {
                ReceptorMark(size: Dimens.icon)
                Text("Receptor")
                    .font(ReceptorType.rowTitle)
                    .foregroundStyle(ReceptorPalette.text)
            }
            Spacer(minLength: 0)
            details
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
    }

    @ViewBuilder
    private var details: some View {
        switch glance {
        case .unknown:
            Text("Open Receptor to check")
                .font(ReceptorType.second)
                .foregroundStyle(ReceptorPalette.text2)
        case .on(let updatedAtMs, let waitingRequests):
            Text("On")
                .font(ReceptorType.title)
                .foregroundStyle(ReceptorPalette.text)
            if waitingRequests > 0 {
                Text(Self.buildWaiting(waitingRequests))
                    .font(ReceptorType.band)
                    .foregroundStyle(ReceptorPalette.ask)
            }
            updated(updatedAtMs)
        case .paused(let updatedAtMs):
            Text("Paused")
                .font(ReceptorType.title)
                .foregroundStyle(ReceptorPalette.text)
            updated(updatedAtMs)
        }
    }

    private func updated(_ updatedAtMs: Int64) -> some View {
        Text("Updated \(PastDay.buildClockWithDay(updatedAtMs, nowMs: nowMs))")
            .font(ReceptorType.second)
            .foregroundStyle(ReceptorPalette.text2)
    }

    static func buildWaiting(_ count: Int) -> String {
        count == 1 ? "Request waiting" : "\(count) requests waiting"
    }
}
