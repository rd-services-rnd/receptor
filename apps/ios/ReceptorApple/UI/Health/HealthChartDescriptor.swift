import Accessibility
import ReceptorCore
import SwiftUI

struct HealthChartDescriptor: AXChartDescriptorRepresentable {
    let summary: HealthSummary
    let text: HealthSummaryText

    func makeChartDescriptor() -> AXChartDescriptor {
        AXChartDescriptor(
            title: text.title,
            summary: [text.figure, text.change].joined(separator: ". "),
            xAxis: AXCategoricalDataAxisDescriptor(title: "Day", categoryOrder: summary.days.map(text.buildDate)),
            yAxis: buildValueAxis(),
            series: [
                AXDataSeriesDescriptor(name: text.title, isContinuous: summary.isDayAverage, dataPoints: summary.days.map(buildPoint)),
            ]
        )
    }

    private func buildValueAxis() -> AXNumericDataAxisDescriptor {
        let values = summary.days.compactMap(\.value) + [summary.average]
        let lowest = summary.isDayAverage ? values.min() ?? 0 : 0
        return AXNumericDataAxisDescriptor(
            title: text.axisUnit,
            range: lowest...max(values.max() ?? lowest, lowest),
            gridlinePositions: []
        ) { text.buildAmount($0) }
    }

    private func buildPoint(_ day: HealthSummaryDay) -> AXDataPoint {
        AXDataPoint(x: text.buildDate(day), y: day.value, additionalValues: [], label: text.buildSpokenDay(day))
    }
}
