import Foundation
import Testing
@testable import Receptor

struct LastSeenTextTests {
    private static let locale = Locale(identifier: "en_GB")
    private static let now = "2026-12-28T12:00:00Z"

    private func build(_ text: String?) throws -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .gmt
        func toMs(_ text: String) throws -> Int64 {
            Int64(try #require(ISO8601DateFormatter().date(from: text)).timeIntervalSince1970 * TimeText.millisecondsPerSecond)
        }
        return LastSeenText.build(try text.map(toMs), nowMs: try toMs(Self.now), calendar: calendar, locale: Self.locale)
    }

    @Test func theLineSaysWhenAPhoneWasLastSeen() throws {
        #expect(try build("2026-12-28T09:00:00Z").hasPrefix("Last seen today at "))
        #expect(try build("2026-12-27T09:00:00Z").hasPrefix("Last seen yesterday at "))
        #expect(try build("2026-12-12T09:00:00Z").contains("12 December"))
        #expect(try build("2025-11-03T09:00:00Z") == "Last seen on 3 November 2025")
    }

    @Test func aPhoneNeverSeenSaysSo() throws {
        #expect(try build(nil) == "Last seen unavailable")
    }
}
