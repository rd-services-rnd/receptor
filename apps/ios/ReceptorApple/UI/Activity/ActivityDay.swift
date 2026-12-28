import Foundation
import ReceptorCore

struct ActivityDay: Identifiable {
    let id: Date
    let title: String
    let entries: [AuditEntry]

    static let weekDays = 6

    static func build(_ entries: [AuditEntry], now: Date, calendar: Calendar = .current) -> [ActivityDay] {
        var order: [Date] = []
        var byDay: [Date: [AuditEntry]] = [:]
        for entry in entries.sorted(by: { $0.seq > $1.seq }) {
            let day = calendar.startOfDay(for: TimeText.toDate(entry.ts))
            if byDay[day] == nil {
                order.append(day)
            }
            byDay[day, default: []].append(entry)
        }
        return order.map { day in
            ActivityDay(id: day, title: buildTitle(day, now: now, calendar: calendar), entries: byDay[day] ?? [])
        }
    }

    private static func buildTitle(_ day: Date, now: Date, calendar: Calendar) -> String {
        let today = calendar.startOfDay(for: now)
        guard let daysAgo = calendar.dateComponents([.day], from: day, to: today).day else {
            return day.formatted(.dateTime.day().month(.wide))
        }
        if daysAgo == 0 {
            return "Today"
        }
        if daysAgo == 1 {
            return "Yesterday"
        }
        if daysAgo <= weekDays {
            return day.formatted(.dateTime.weekday(.wide))
        }
        return day.formatted(.dateTime.day().month(.wide))
    }
}
