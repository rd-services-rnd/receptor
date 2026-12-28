import ReceptorCore
import SwiftUI

struct HomeHealthSection: View {
    @Environment(HealthTrends.self) private var trends
    @Environment(\.locale) private var locale
    @Environment(\.scenePhase) private var phase

    var body: some View {
        Section {
            NavigationLink(value: HomeRoute.health) {
                IconRow(symbolName: IosAbility.health.symbolName, title: HealthCopy.weekTitle, detail: detail)
            }
            .accessibilityIdentifier(ScreenIds.homeHealth)
            .task(id: phase) {
                guard phase == .active else { return }
                await trends.readWeek()
            }
        } header: {
            SectionTitle(title: HealthCopy.pageTitle)
        }
    }

    private var detail: String {
        guard trends.week.isEmpty else {
            return HealthWeekText.build(trends.week, locale: locale)
        }
        return switch trends.weekStage {
        case .unread, .reading: HealthCopy.reading
        case .read: HealthWeekText.build([], locale: locale)
        case .failed: HealthCopy.readFailed
        }
    }
}
