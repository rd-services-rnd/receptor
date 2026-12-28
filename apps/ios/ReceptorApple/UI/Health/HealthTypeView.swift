import ReceptorCore
import SwiftUI

struct HealthTypeView: View {
    @Environment(OwnerModel.self) private var model
    @Environment(HealthTrends.self) private var trends
    @Environment(\.timeZone) private var zone
    @Environment(\.locale) private var locale
    @Environment(\.scenePhase) private var phase
    @Environment(\.dynamicTypeSize) private var textSize
    let type: HealthType

    var body: some View {
        let isOn = model.state.usableDeviceAbilities.contains(.health)
        Group {
            if !isOn {
                HealthOffView()
            } else if let summary = trends.findSummary(type) {
                content(summary)
            } else if trends.stage == .read {
                NoticePage(
                    symbolName: IosAbility.health.symbolName,
                    title: HealthCopy.nothingToShow,
                    line: HealthCopy.nothingToShowReason
                )
            } else if trends.stage == .failed {
                NoticePage(symbolName: IosAbility.health.symbolName, title: HealthCopy.readFailed)
            } else {
                ProgressView(HealthCopy.reading)
            }
        }
        .navigationTitle(type.label)
        .toolbarTitleDisplayMode(.inline)
        .task(id: phase) {
            guard phase == .active else { return }
            await trends.read([type])
        }
        .screenId(ScreenIds.healthTypePage)
    }

    private func content(_ summary: HealthSummary) -> some View {
        let text = HealthSummaryText(summary, zone: zone, locale: locale)
        return List {
            Section {
                VStack(alignment: .leading, spacing: Dimens.itemGap) {
                    HealthFigure(text: text)
                        .accessibilityElement(children: .combine)
                    HealthChart(summary: summary, zone: zone, locale: locale)
                        .frame(height: Dimens.pageChart)
                        .accessibilityChartDescriptor(HealthChartDescriptor(summary: summary, text: text))
                }
                .padding(.vertical, Dimens.labelGap)
            } footer: {
                Text(text.caption)
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.text2)
            }
            Section {
                LabeledContent("These \(text.periodLength)", value: text.period)
                LabeledContent("The \(text.periodLength) before", value: text.earlier)
                if let highest = text.highest {
                    LabeledContent("Highest day", value: highest)
                }
                LabeledContent("Days recorded", value: text.daysRecorded)
            }
            .labeledContentStyle(CardFactStyle())
            .multilineTextAlignment(textSize.isAccessibilitySize ? .leading : .trailing)
            Section {
                Text(text.method)
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text)
            } header: {
                SectionTitle(title: HealthCopy.methodTitle)
            } footer: {
                HealthOrigin()
            }
        }
        .receptorList()
    }
}
