import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

struct ItemTimeTextTests {
    private static let london = TimeZone(identifier: "Europe/London")!
    private static let british = Locale(identifier: "en_GB")

    private func build(_ text: String, zone: String? = nil, phone: TimeZone = ChangeFixtures.melbourne) -> String {
        ItemTimeText(zone: phone, locale: Self.british).buildMoment(ChangeFixtures.ms(text), zoneId: zone)
    }

    @Test(arguments: [
        ("2027-04-04T02:30:00+11:00", "02:30 (UTC+11:00)"), ("2027-04-04T02:30:00+10:00", "02:30 (UTC+10:00)"),
    ])
    func aTimeThatHappensTwiceInMelbourneShowsWhichOneItIs(written: String, shown: String) {
        #expect(build(written).hasSuffix("4 Apr 2027, \(shown)"))
    }

    @Test(arguments: [
        ("2026-10-25T01:30:00+01:00", "01:30 (UTC+01:00)"), ("2026-10-25T01:30:00Z", "01:30 (UTC+00:00)"),
    ])
    func aTimeThatHappensTwiceInLondonShowsWhichOneItIs(written: String, shown: String) {
        #expect(build(written, phone: Self.london).hasSuffix("25 Oct 2026, \(shown)"))
    }

    @Test func theOffsetFollowsTheNameOfAnotherZone() {
        #expect(build("2027-04-04T02:30:00+11:00", zone: "Australia/Melbourne", phone: Self.london)
            .hasSuffix("4 Apr 2027, 02:30 (Melbourne time, UTC+11:00)"))
    }

    @Test(arguments: ["2027-04-04T01:59:00+11:00", "2027-04-04T03:00:00+10:00", "2026-10-04T03:00:00+11:00", "2026-07-03T09:00:00+10:00"])
    func aTimeThatHappensOnceShowsNoOffset(written: String) {
        let clock = written.dropFirst(11).prefix(5)
        #expect(build(written).hasSuffix(" \(clock)"))
        #expect(build(written, zone: "Australia/Melbourne", phone: Self.london).hasSuffix(" \(clock) (Melbourne time)"))
    }

    @Test func movingAnEventToTheSecondOfTwoEqualTimesShowsTheChange() throws {
        let timing = EventTiming(
            startMs: ChangeFixtures.ms("2027-04-04T02:30:00+11:00"),
            endMs: ChangeFixtures.ms("2027-04-04T04:00:00+10:00"),
            isAllDay: false,
            timeZoneId: "Australia/Melbourne"
        )
        let call = try IosCommandCall.parse(argv: [
            "calendar", "edit", "e1", "--start", "2027-04-04T02:30+10:00", "--end", "2027-04-04T04:00",
        ])
        let text = ItemTimeText(zone: ChangeFixtures.melbourne, locale: Self.british)
        let change = try EventChanges(store: FakeEventStore(ChangeFixtures.event(timing: timing)), time: text).prepare(call)
        #expect(change.preview.rows.contains(.change(
            label: "Starts",
            before: build("2027-04-04T02:30:00+11:00"),
            after: build("2027-04-04T02:30:00+10:00")
        )))
        #expect(build("2027-04-04T02:30:00+11:00") != build("2027-04-04T02:30:00+10:00"))
    }
}
