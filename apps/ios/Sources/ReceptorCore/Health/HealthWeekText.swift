import Foundation

public enum HealthWeekText {
    public static let types: [HealthType] = [.steps, .sleep]

    public static func build(_ summaries: [HealthSummary], locale: Locale) -> String {
        let parts = types.compactMap { type in
            summaries.first { $0.type == type }.map { buildPart($0, locale: locale) }
        }
        return parts.isEmpty ? "No steps or sleep to show" : "\(parts.joined(separator: " and ")) a day"
    }

    private static func buildPart(_ summary: HealthSummary, locale: Locale) -> String {
        let amount = HealthAmountText(type: summary.type, locale: locale).buildWithUnit(summary.average)
        return summary.type == .sleep ? "\(amount) of sleep" : amount
    }
}
