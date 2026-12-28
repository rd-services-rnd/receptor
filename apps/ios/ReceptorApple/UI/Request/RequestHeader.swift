import ReceptorCore
import SwiftUI

struct RequestHeader: View {
    let request: CommandAsk

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { context in
            let remainingSeconds = Self.remainingSeconds(request, at: context.date)
            let isFinal = remainingSeconds <= AnswerGuard.finalSeconds
            VStack(spacing: Dimens.itemGap) {
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: Dimens.labelGap) {
                        brand
                        Spacer()
                        buildCountdown(remainingSeconds, isFinal: isFinal)
                    }
                    VStack(alignment: .leading, spacing: Dimens.labelGap) {
                        HStack(spacing: Dimens.labelGap) { brand }
                        buildCountdown(remainingSeconds, isFinal: isFinal)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                ProgressView(value: Self.fraction(remainingSeconds))
                    .tint(isFinal ? ReceptorPalette.ask : ReceptorPalette.ink)
                    .accessibilityHidden(true)
            }
            .foregroundStyle(ReceptorPalette.text)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Request expires at \(TimeText.buildClock(request.expiresAtMs))")
    }

    @ViewBuilder
    private var brand: some View {
        ReceptorMark(size: Dimens.icon)
        Text("Receptor")
            .font(ReceptorType.rowTitle)
    }

    private func buildCountdown(_ remainingSeconds: Int, isFinal: Bool) -> some View {
        Text("Expires in \(TimeText.buildCountdown(seconds: remainingSeconds))")
            .font(ReceptorType.countdown)
            .foregroundStyle(isFinal ? ReceptorPalette.ask : ReceptorPalette.text2)
            .accessibilityHidden(true)
    }

    static func remainingSeconds(_ request: CommandAsk, at date: Date) -> Int {
        let nowMs = Int64(date.timeIntervalSince1970 * TimeText.millisecondsPerSecond)
        return max(0, Int((request.expiresAtMs - nowMs) / Int64(TimeText.millisecondsPerSecond)))
    }

    static func fraction(_ remainingSeconds: Int) -> Double {
        let totalSeconds = Double(CallDeadline.callMs) / TimeText.millisecondsPerSecond
        return min(1, Double(remainingSeconds) / totalSeconds)
    }
}
