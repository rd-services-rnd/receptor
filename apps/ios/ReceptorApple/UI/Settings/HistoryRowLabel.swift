import ReceptorCore
import SwiftUI

struct HistoryRowLabel: View {
    let item: ConnectionEvent

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.labelGap) {
            Text(DiagnosticsText.label(item.event))
            ViewThatFits(in: .horizontal) {
                HStack { timing }
                VStack(alignment: .leading, spacing: Dimens.labelGap) { timing }
            }
            .font(ReceptorType.second.monospacedDigit())
            .foregroundStyle(ReceptorPalette.text2)
        }
        .lineLimit(nil)
        .fixedSize(horizontal: false, vertical: true)
    }

    @ViewBuilder private var timing: some View {
        let date = Date(timeIntervalSince1970: Double(item.atMs) / 1000)
        Text(date, format: .dateTime.day().month().hour().minute().second())
        if let ms = DiagnosticsText.durationMs(item.event) {
            Text(Duration.milliseconds(ms), format: .units(
                allowed: [.hours, .minutes, .seconds, .milliseconds], width: .narrow, maximumUnitCount: 2
            ))
        }
    }
}
