import Foundation

enum SeederScreen {
    static let bundleId = "app.receptor.storeshots.seeder"
    static let status = "seeder.status"
    static let working = "working"
    static let failurePrefix = "failed: "
    static let seeded = "seeded"
}

enum SeedDay {
    static func toDate(daysAgo: Int, hour: Int, minute: Int = 0) -> Date {
        let calendar = Calendar(identifier: .gregorian)
        let start = calendar.startOfDay(for: Date())
        let day = calendar.date(byAdding: .day, value: -daysAgo, to: start) ?? start
        return calendar.date(bySettingHour: hour, minute: minute, second: 0, of: day) ?? day
    }
}
