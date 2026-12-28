import Foundation
import ReceptorCore

struct ActivityDay: Identifiable {
    let id: Date
    let title: String
    let entries: [AuditEntry]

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
            ActivityDay(id: day, title: PastDay.find(day, now: now, calendar: calendar).title, entries: byDay[day] ?? [])
        }
    }
}
