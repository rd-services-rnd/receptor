import ReceptorCore
import SwiftUI

struct HealthCard: View {
    @Environment(\.timeZone) private var zone
    @Environment(\.locale) private var locale
    let summary: HealthSummary

    var body: some View {
        let text = HealthSummaryText(summary, zone: zone, locale: locale)
        VStack(alignment: .leading, spacing: Dimens.labelGap) {
            Text(text.title)
                .font(ReceptorType.rowTitle)
            HealthFigure(text: text)
            HealthChart(summary: summary, zone: zone, locale: locale)
                .frame(height: Dimens.cardChart)
        }
        .foregroundStyle(ReceptorPalette.text)
        .padding(.vertical, Dimens.labelGap)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(text.spoken)
        .accessibilityChartDescriptor(HealthChartDescriptor(summary: summary, text: text))
    }
}

struct HealthFigure: View {
    let text: HealthSummaryText

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.unit) {
            Text(text.figure)
                .font(ReceptorType.title)
                .foregroundStyle(ReceptorPalette.text)
            Text(text.change)
                .font(ReceptorType.second)
                .foregroundStyle(ReceptorPalette.text2)
        }
    }
}
