import ReceptorCore
import SwiftUI

struct HealthChartPicture: View {
    nonisolated static let size = CGSize(width: 720, height: 560)

    let summary: HealthSummary
    let zone: TimeZone
    let locale: Locale

    var body: some View {
        let text = HealthSummaryText(summary, zone: zone, locale: locale)
        VStack(alignment: .leading, spacing: Dimens.labelGap) {
            Text(text.title)
                .font(ReceptorType.bannerTitle)
            Text("\(text.periodLength), \(text.period)")
                .foregroundStyle(ReceptorPalette.text2)
            Text(text.figure)
                .font(ReceptorType.title)
            Text(text.change)
                .foregroundStyle(ReceptorPalette.text2)
            HealthChart(summary: summary, zone: zone, locale: locale)
                .frame(maxHeight: .infinity)
            Text(HealthCopy.dashedLine)
            Text(text.caption)
        }
        .font(ReceptorType.second)
        .foregroundStyle(ReceptorPalette.text)
        .padding(Dimens.section)
        .frame(width: Self.size.width, height: Self.size.height, alignment: .leading)
        .background(ReceptorPalette.surface)
        .environment(\.colorScheme, .light)
        .environment(\.dynamicTypeSize, .large)
        .environment(\.timeZone, zone)
        .environment(\.locale, locale)
    }
}
