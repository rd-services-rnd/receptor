import ReceptorCore
import SwiftUI

struct HealthView: View {
    private struct Reading: Equatable {
        let period: HealthPeriod
        let isActive: Bool
        let isOn: Bool
    }

    @Environment(OwnerModel.self) private var model
    @Environment(HealthTrends.self) private var trends
    @Environment(\.scenePhase) private var phase

    var body: some View {
        let isOn = model.state.usableDeviceAbilities.contains(.health)
        Group {
            if isOn {
                content
            } else {
                HealthOffView()
            }
        }
        .navigationTitle(HealthCopy.pageTitle)
        .toolbarTitleDisplayMode(.inline)
        .task(id: Reading(period: trends.period, isActive: phase == .active, isOn: isOn)) {
            guard isOn, phase == .active else { return }
            await trends.readAll()
        }
        .screenId(ScreenIds.health)
    }

    private var content: some View {
        List {
            Section {
                periodPicker
                    .bareRow()
            }
            ForEach(trends.summaries) { summary in
                Section {
                    NavigationLink(value: HomeRoute.healthType(summary.type)) {
                        HealthCard(summary: summary)
                    }
                    .accessibilityIdentifier(ScreenIds.healthCard(summary.type.key))
                }
            }
            Section {
                status
            } footer: {
                HealthOrigin()
            }
        }
        .receptorList(startsWith: .bareRow)
    }

    private var periodPicker: some View {
        Picker("Days", selection: Binding(get: { trends.period }, set: { trends.select($0) })) {
            ForEach(HealthPeriod.allCases, id: \.self) { period in
                Text("\(period.days) days").tag(period)
            }
        }
        .pickerStyle(.segmented)
        .labelsHidden()
        .accessibilityIdentifier(ScreenIds.healthPeriod)
    }

    @ViewBuilder
    private var status: some View {
        switch trends.stage {
        case .failed:
            HealthStatusText(text: HealthCopy.readFailed)
        case .read where trends.summaries.isEmpty:
            HealthStatusText(text: HealthCopy.nothingToShow)
        case .unread, .reading:
            if trends.summaries.isEmpty {
                ProgressView(HealthCopy.reading)
                    .frame(maxWidth: .infinity)
            }
        case .read:
            EmptyView()
        }
    }
}

struct HealthStatusText: View {
    let text: String

    var body: some View {
        Text(text)
            .font(ReceptorType.body)
            .foregroundStyle(ReceptorPalette.text2)
    }
}

struct HealthOrigin: View {
    var body: some View {
        Text(HealthSummaryText.buildOrigin(device: DeviceWord.noun))
            .font(ReceptorType.second)
            .foregroundStyle(ReceptorPalette.text2)
    }
}

struct HealthOffView: View {
    var body: some View {
        ContentUnavailableView(HealthCopy.off, systemImage: IosAbility.health.symbolName, description: Text(HealthCopy.turnOn))
            .background(ReceptorPalette.bg)
    }
}
