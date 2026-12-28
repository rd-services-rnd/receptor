import Charts
import ReceptorCore
import SwiftUI

struct HealthChart: View {
    static let averageDash: [CGFloat] = [4, 4]
    static let barRadius: CGFloat = 3
    static let valueLines = 3

    @Environment(\.dynamicTypeSize) private var textSize
    let summary: HealthSummary
    let text: HealthSummaryText
    let layout: HealthChartLayout

    init(summary: HealthSummary, zone: TimeZone, locale: Locale) {
        self.summary = summary
        text = HealthSummaryText(summary, zone: zone, locale: locale)
        layout = HealthChartLayout(summary, zone: zone, locale: locale)
    }

    var body: some View {
        Chart {
            if layout.isBars {
                bars
            } else {
                lines
            }
            RuleMark(y: .value("Average", text.toShown(summary.average)))
                .lineStyle(StrokeStyle(lineWidth: Dimens.hairline, dash: Self.averageDash))
                .foregroundStyle(ReceptorPalette.text2)
                .accessibilityLabel("Average")
                .accessibilityValue(text.averageAmount)
        }
        .chartXScale(domain: TimeText.toDate(layout.startMs)...TimeText.toDate(layout.endMs))
        .chartYScale(domain: .automatic(includesZero: layout.isBars))
        .chartXAxis { dayAxis }
        .chartYAxis {
            AxisMarks(values: .automatic(desiredCount: Self.valueLines))
        }
        .chartYAxisLabel(text.axisUnit)
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
    }

    private var bars: some ChartContent {
        ForEach(summary.days, id: \.startMs) { day in
            if let value = day.value {
                BarMark(
                    x: .value("Day", TimeText.toDate(day.startMs), unit: .day),
                    y: .value(text.axisUnit, text.toShown(value))
                )
                .cornerRadius(Self.barRadius)
                .foregroundStyle(ReceptorPalette.ok)
                .accessibilityLabel(text.buildDate(day))
                .accessibilityValue(text.buildAmount(value))
            }
        }
    }

    private var lines: some ChartContent {
        ForEach(summary.listRuns(), id: \.first?.startMs) { run in
            ForEach(run, id: \.startMs) { day in
                if let value = day.value {
                    LineMark(
                        x: .value("Day", TimeText.toDate(day.startMs), unit: .day),
                        y: .value(text.axisUnit, text.toShown(value)),
                        series: .value("Days in a row", String(run.first?.startMs ?? 0))
                    )
                    .foregroundStyle(ReceptorPalette.ok)
                    .accessibilityHidden(true)
                    PointMark(
                        x: .value("Day", TimeText.toDate(day.startMs), unit: .day),
                        y: .value(text.axisUnit, text.toShown(value))
                    )
                    .symbolSize(summary.period == .week ? Dimens.chartPoint : Dimens.chartPointSmall)
                    .foregroundStyle(ReceptorPalette.ok)
                    .accessibilityLabel(text.buildDate(day))
                    .accessibilityValue(text.buildAmount(value))
                }
            }
        }
    }

    private var dayAxis: some AxisContent {
        AxisMarks(preset: .aligned, values: layout.tickDays.map { TimeText.toDate(layout.toMiddleMs($0)) }) { tick in
            if let date = tick.as(Date.self) {
                AxisValueLabel(anchor: .top, collisionResolution: .greedy) {
                    Text(layout.buildTickLabel(middleMs: CommandTime.toMs(date), isLargeText: textSize.isAccessibilitySize))
                }
            }
        }
    }
}
