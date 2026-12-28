import Foundation

struct HealthAmountText: Sendable {
    private static let minutesPerHour = 60

    let type: HealthType
    let locale: Locale

    var isCounted: Bool {
        type == .steps || type == .floors
    }

    var axisUnit: String {
        switch type {
        case .distance: "km"
        case .sleep: "hours"
        case .exercise: "minutes"
        case .hydration: "L"
        default: type.dailyUnit ?? ""
        }
    }

    func toShown(_ value: Double) -> Double {
        type == .distance ? value / 1000 : value
    }

    func build(_ value: Double) -> String {
        switch type {
        case .sleep: buildLength(minutes: Int((value * Double(Self.minutesPerHour)).rounded()))
        case .steps, .floors: buildNumber(value)
        case .bodyFat: "\(buildNumber(value))%"
        case .exercise: "\(buildNumber(value)) min"
        default: "\(buildNumber(value)) \(axisUnit)"
        }
    }

    func buildWithUnit(_ value: Double) -> String {
        guard isCounted else {
            return build(value)
        }
        let unit = value == 1 ? String(axisUnit.dropLast()) : axisUnit
        return "\(build(value)) \(unit)"
    }

    private func buildLength(minutes: Int) -> String {
        let (hours, rest) = minutes.quotientAndRemainder(dividingBy: Self.minutesPerHour)
        let parts = [hours == 0 ? nil : "\(hours) h", rest == 0 && hours > 0 ? nil : "\(rest) min"]
        return parts.compactMap { $0 }.joined(separator: " ")
    }

    private func buildNumber(_ value: Double) -> String {
        toShown(type.roundFigure(value)).formatted(.number.precision(.fractionLength(0...2)).locale(locale))
    }
}
