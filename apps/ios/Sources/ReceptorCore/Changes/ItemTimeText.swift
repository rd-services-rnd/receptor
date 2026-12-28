import Foundation

public struct ItemTimeText: Sendable {
    public let zone: TimeZone
    public let locale: Locale

    public init(zone: TimeZone, locale: Locale) {
        self.zone = zone
        self.locale = locale
    }

    func buildDay(_ ms: Int64) -> String {
        format(ms, template: "EEEdMMMyyyy", zone: zone)
    }

    func buildMoment(_ ms: Int64, zoneId: String?) -> String {
        let itemZone = findZone(zoneId)
        let text = "\(format(ms, template: "EEEdMMMyyyy", zone: itemZone)), \(format(ms, template: "jmm", zone: itemZone))"
        let notes = [
            itemZone.identifier == zone.identifier ? nil : Self.buildZoneName(itemZone.identifier),
            Self.isRepeatedTime(ms, zone: itemZone) ? "UTC\(WrittenTime.buildOffset(ms, zone: itemZone))" : nil,
        ].compactMap { $0 }
        return notes.isEmpty ? text : "\(text) (\(notes.joined(separator: ", ")))"
    }

    func buildClock(_ ms: Int64, zoneId: String?) -> String {
        format(ms, template: "jmm", zone: findZone(zoneId))
    }

    func buildShown(_ ms: Int64, nowMs: Int64) -> String {
        "\(findNearDay(ms, nowMs: nowMs) ?? buildDay(ms)), \(buildClock(ms, zoneId: nil))"
    }

    func buildPast(_ ms: Int64, nowMs: Int64) -> String {
        let day = findNearDay(ms, nowMs: nowMs)?.lowercased() ?? "on \(buildDay(ms))"
        return "\(day) at \(buildClock(ms, zoneId: nil))"
    }

    private func findNearDay(_ ms: Int64, nowMs: Int64) -> String? {
        let calendar = CalendarDay.gregorian(in: zone)
        let days = calendar.dateComponents(
            [.day],
            from: calendar.startOfDay(for: Date(timeIntervalSince1970: Double(nowMs) / 1000)),
            to: calendar.startOfDay(for: Date(timeIntervalSince1970: Double(ms) / 1000))
        ).day
        return switch days {
        case -1: "Yesterday"
        case 0: "Today"
        case 1: "Tomorrow"
        default: nil
        }
    }

    func findZone(_ id: String?) -> TimeZone {
        id.flatMap(TimeZone.init(identifier:)) ?? zone
    }

    static func buildZoneName(_ id: String) -> String {
        guard let place = id.split(separator: "/").last, id.contains("/") else {
            return id
        }
        return "\(place.replacingOccurrences(of: "_", with: " ")) time"
    }

    private static func isRepeatedTime(_ ms: Int64, zone: TimeZone) -> Bool {
        WrittenTime.listMoments(.build(ms, zone: zone), .build(ms, zone: zone), zone: zone).count > 1
    }

    private func format(_ ms: Int64, template: String, zone: TimeZone) -> String {
        let formatter = DateFormatter()
        formatter.locale = locale
        formatter.timeZone = zone
        formatter.setLocalizedDateFormatFromTemplate(template)
        return formatter.string(from: Date(timeIntervalSince1970: Double(ms) / 1000))
    }
}
