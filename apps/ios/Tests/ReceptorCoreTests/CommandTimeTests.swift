import Foundation
import Testing
@testable import ReceptorCore

struct CommandTimeTests {
    private let time = CommandTime(nowMs: 1_765_700_000_000, timeZone: .gmt)

    @Test func lengthsCountBackForThePastAndForwardForTheFuture() throws {
        #expect(try time.parse("2h", option: "since", direction: .past) == 1_765_700_000_000 - 7_200_000)
        #expect(try time.parse("3d", option: "to", direction: .future) == 1_765_700_000_000 + 259_200_000)
        #expect(try time.parse("now", option: "from", direction: .future) == 1_765_700_000_000)
    }

    @Test func datesAndTimesReadInTheGivenZoneUnlessTheyNameOne() throws {
        #expect(try time.parse("2026-10-14", option: "since", direction: .past) == 1_791_936_000_000)
        #expect(try time.parse("2026-10-14T09:30", option: "since", direction: .past) == 1_791_970_200_000)
        #expect(try time.parse("2026-10-14T09:30:00+10:00", option: "since", direction: .past) == 1_791_934_200_000)
    }

    @Test func formatIsInternetTimeInTheZone() {
        #expect(time.format(1_791_970_200_000) == "2026-10-14T09:30:00Z")
    }

    @Test func nonsenseIsAUsageErrorNamingTheOption() {
        #expect(throws: UsageError("--since needs a time like 2026-10-14, 2026-10-14T09:30 or 2h, got 'soon'")) {
            try time.parse("soon", option: "since", direction: .past)
        }
    }

    @Test func durationsNeedAUnitAndALength() throws {
        #expect(try CommandTime.parseDurationMs("500ms", option: "duration") == 500)
        #expect(try CommandTime.parseDurationMs("10s", option: "duration") == 10_000)
        #expect(throws: UsageError.self) { try CommandTime.parseDurationMs("10", option: "duration") }
        #expect(throws: UsageError.self) { try CommandTime.parseDurationMs("0s", option: "duration") }
    }

    @Test(arguments: ["-9223372036854775807ms", "-2h", "9223372036854775807ms", "9223372036854775807w", "999999w"])
    func aNegativeOrTooLongLengthIsAUsageError(text: String) {
        let expected = UsageError("--since needs a time like 2026-10-14, 2026-10-14T09:30 or 2h, got '\(text)'")
        for direction in [CommandTime.Direction.past, .future] {
            #expect(throws: expected) { try time.parse(text, option: "since", direction: direction) }
        }
    }

    @Test(arguments: ["99999-01-01", "999999999999999999-01-01", "999999999999999999-01-01T00:00", "999999999999999999-01-01T00:00:00Z"])
    func aDateOutOfRangeIsAUsageError(text: String) {
        #expect(throws: UsageError.self) { try time.parse(text, option: "since", direction: .past) }
    }

    @Test func aDateOutOfRangeBecomesTheNearestReadableTime() {
        #expect(CommandTime.toMs(Date(timeIntervalSince1970: 1e300)) == CommandTime.readableMs.upperBound)
        #expect(CommandTime.toMs(Date(timeIntervalSince1970: -1e300)) == CommandTime.readableMs.lowerBound)
        #expect(CommandTime.toMs(.distantPast) == CommandTime.readableMs.lowerBound)
        #expect(CommandTime.toMs(Date(timeIntervalSince1970: 1.5)) == 1500)
    }

    @Test func aLengthThatIsNegativeOrTooLongIsNoDuration() {
        for text in ["-10s", "9223372036854775807w"] {
            #expect(throws: UsageError("--duration needs a length like 10s, 500ms or 2m, got '\(text)'")) {
                try CommandTime.parseDurationMs(text, option: "duration")
            }
        }
    }
}
