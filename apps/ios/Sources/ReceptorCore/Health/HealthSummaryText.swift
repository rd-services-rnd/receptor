import Foundation

public struct HealthSummaryText: Sendable {
    private static let recordedOnly = "The average counts only days with data."
    private static let countedOnce = "An iPhone and an Apple Watch aren’t counted twice."

    private let summary: HealthSummary
    private let zone: TimeZone
    private let locale: Locale
    private let amount: HealthAmountText

    public init(_ summary: HealthSummary, zone: TimeZone, locale: Locale) {
        self.summary = summary
        self.zone = zone
        self.locale = locale
        amount = HealthAmountText(type: summary.type, locale: locale)
    }

    public var title: String {
        summary.type.label
    }

    public var figure: String {
        buildFigure(summary.average)
    }

    public var averageAmount: String {
        amount.build(summary.average)
    }

    public var change: String {
        let before = "the \(summary.period.days) days before"
        switch summary.earlier {
        case .noData: return "No data for \(before), so no change is shown"
        case .notShared: return "iOS shares only recent data, so no change is shown"
        case .average: break
        }
        guard let change = summary.change, change != 0 else {
            return "The same as \(before)"
        }
        return "\(amount.build(abs(change))) \(getComparison(isRise: change > 0)) than \(before)"
    }

    public var period: String {
        guard let first = summary.days.first, let last = summary.days.last else {
            return ""
        }
        return "\(buildDate(first)) to \(buildDate(last))"
    }

    public var periodLength: String {
        "\(summary.period.days) days"
    }

    public var earlier: String {
        summary.previousAverage.map(buildFigure) ?? "Unknown"
    }

    public var daysRecorded: String {
        let recorded = "\(summary.daysRecorded) of \(summary.period.days)"
        return summary.previousDaysRecorded.map { "\(recorded), and \($0) of \(summary.period.days) before" } ?? recorded
    }

    public var highest: String? {
        summary.highest.flatMap(buildDayAmount)
    }

    public var axisUnit: String {
        amount.axisUnit
    }

    public var caption: String {
        summary.type.isCountedOnce ? "\(Self.recordedOnly) \(Self.countedOnce)" : Self.recordedOnly
    }

    public var method: String {
        summary.type.averageMethod
    }

    public var spoken: String {
        [title, figure, change].joined(separator: ", ")
    }

    public func toShown(_ value: Double) -> Double {
        amount.toShown(value)
    }

    public func buildSpokenDay(_ day: HealthSummaryDay) -> String {
        "\(buildDate(day)), \(day.value.map(amount.buildWithUnit) ?? "no data")"
    }

    public func buildAmount(_ value: Double) -> String {
        amount.buildWithUnit(value)
    }

    public func buildDate(_ day: HealthSummaryDay) -> String {
        var style = Date.FormatStyle.dateTime.day().month(.wide).locale(locale)
        style.timeZone = zone
        return HealthTimes.toDate(day.startMs).formatted(style)
    }

    public static func buildOrigin(device: String) -> String {
        "Worked out on this \(device) from Apple Health. Receptor doesn’t save it. Not medical advice."
    }

    private func buildDayAmount(_ day: HealthSummaryDay) -> String? {
        day.value.map { "\(amount.build($0)) on \(buildDate(day))" }
    }

    private func buildFigure(_ value: Double) -> String {
        let ending = switch summary.type.daily?.averageBasis {
        case .workoutMinutes: "on workout days"
        case .dayAverages: "on average"
        default: "a day"
        }
        return "\(amount.build(value)) \(ending)"
    }

    private func getComparison(isRise: Bool) -> String {
        if summary.isDayAverage {
            return isRise ? "higher" : "lower"
        }
        if isRise {
            return "more"
        }
        return amount.isCounted ? "fewer" : "less"
    }
}
