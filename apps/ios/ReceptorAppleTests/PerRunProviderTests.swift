import ReceptorCore
import Synchronization
import Testing
@testable import Receptor

struct PerRunProviderTests {
    @Test func everyRunReadsFromASourceBuiltForIt() async throws {
        let events = Mutex<[CalendarEvent]>([])
        let provider = PerRunProvider {
            CalendarProvider(
                source: FakeCalendarSource(access: FakeAccess(.granted), events: events.withLock { $0 }),
                environment: CapabilityFixture.buildEnvironment()
            )
        }

        let before = try await CapabilityFixture.run(provider, "calendar events")
        events.withLock { $0 = [CalendarProviderTests.dinner] }
        let after = try await CapabilityFixture.run(provider, "calendar events")

        #expect(!before.output.contains("Dinner"))
        #expect(after.output.contains("Dinner"))
        #expect(provider.commands == [.calendarList, .calendarEvents])
    }
}
