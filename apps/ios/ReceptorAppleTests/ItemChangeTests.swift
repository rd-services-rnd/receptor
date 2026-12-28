import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

@MainActor
struct ItemChangeTests {
    private static let add = ["calendar", "add", "--title", "Dentist", "--start", "2026-07-03T09:00", "--end", "2026-07-03T10:00"]
    private static let delete = ["calendar", "delete", "E1"]

    private struct Run {
        let result: ToolResult
        let audit: AuditLog
        let references: ActivityReferences
        let asker: RecordingAsker

        var output: String {
            guard case .object(let fields) = result.structured, case .string(let output) = fields["output"] else {
                return ""
            }
            return output
        }
    }

    private func run(
        _ argv: [String],
        calendar: FakeCalendarSource,
        contactsAccess: IosAccess = .granted,
        mode: AgentMode = .careful,
        canAskToChange: Bool = true,
        asker: RecordingAsker = RecordingAsker(answer: nil)
    ) async throws -> Run {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let clock = FixedClock(nowValueMs: CapabilityFixture.nowMs)
        let store = FileOwnerStore(folder: temporary.folder)
        #expect(store.save(OwnerFixture.buildState(mode: mode, canAskToChange: canAskToChange)))
        let audit = AuditLog(store: InMemoryAuditStore(), clock: clock)
        let model = OwnerModel(
            ownerStore: store,
            oauthStore: InMemoryOAuthStore(),
            audit: audit,
            biometric: CountingBiometric(),
            clock: clock,
            status: FileStatusPublisher(folder: temporary.folder)
        )
        let changes = ItemChangeProvider(
            contacts: FakeContactsSource(access: FakeAccess(contactsAccess), cards: [ContactsProviderTests.sam]),
            calendar: calendar,
            reminders: FakeRemindersSource(items: []),
            health: HealthFake().buildChangeProvider(),
            environment: CapabilityFixture.buildEnvironment(),
            locale: Locale(identifier: "en_AU")
        )
        let references = ActivityReferences.buildInMemory()
        let runner = AppCommandRunner(
            ownerStore: store,
            audit: audit,
            references: references,
            clock: clock,
            providers: [],
            changes: changes,
            model: model,
            asker: asker,
            readMarks: ReadMarks(sessions: AgentSessions(instanceId: "instance"), clock: clock),
            deviceNoun: "iPhone"
        )
        let input = try ExecInput.parse(["cmd": .string("receptor " + argv.joined(separator: " "))])
        let result = try await runner.run(argv: argv, stdin: nil, input: input, context: OwnerFixture.buildContext())
        return Run(result: result, audit: audit, references: references, asker: asker)
    }

    @Test func anAddedEventCanBeOpenedFromItsActivityEntryAndADeletedOneCannot() async throws {
        let added = try await run(Self.add, calendar: buildCalendar())
        let deleted = try await run(Self.delete, calendar: buildCalendar())

        let addedSeq = try #require(added.audit.recent(limit: 1).first).seq
        #expect(added.references.findEntry(seq: addedSeq)?.items == [.event(id: "E2", startMs: nil)])
        let deletedSeq = try #require(deleted.audit.recent(limit: 1).first).seq
        #expect(deleted.references.findEntry(seq: deletedSeq) == nil)
    }

    private func buildCalendar(events: [CalendarEvent] = [CalendarProviderTests.dinner]) -> FakeCalendarSource {
        FakeCalendarSource(access: FakeAccess(.granted), events: events)
    }

    @Test func anApprovedAddIsWrittenShownAndRecorded() async throws {
        let calendar = buildCalendar(events: [])
        let run = try await run(Self.add, calendar: calendar)

        #expect(!run.result.isError)
        #expect(run.asker.changes.map(\.kind) == [.add])
        #expect(calendar.stored.item?.title == "Dentist")
        #expect(run.output.hasPrefix("{\"id\":\"E2\",\"calendar\":\"Home\",\"title\":\"Dentist\",\"start\":\"2026-07-03T09:00:00Z\""))
        let entry = try #require(run.audit.recent(limit: 1).first)
        #expect(entry.action == "calendar.add")
        #expect(entry.detail == run.asker.changes[0].item)
    }

    @Test func aDeleteAnswersWithTheId() async throws {
        let calendar = buildCalendar()
        let run = try await run(Self.delete, calendar: calendar)

        #expect(run.output == "{\"id\":\"E1\",\"deleted\":true}\n")
        #expect(calendar.stored.item == nil)
    }

    @Test(arguments: [RefusalReason.declined, .noAnswer, .busy])
    func withoutApprovalNothingChangesAndTheRefusalIsRecorded(reason: RefusalReason) async throws {
        let calendar = buildCalendar()
        let run = try await run(Self.delete, calendar: calendar, asker: RecordingAsker(answer: Reasons.fail(reason, "No.")))

        #expect(run.result.isError)
        #expect(calendar.stored.writeCount == 0)
        #expect(run.audit.recent(limit: 1).first?.action == "calendar.delete")
        #expect(run.audit.recent(limit: 1).first?.outcome == reason.exitCode.protocolName.lowercased())
    }

    @Test func anEventChangedWhileAskingIsLeftAlone() async throws {
        let calendar = buildCalendar()
        let moved = CalendarEvent(
            id: "E1",
            calendar: CalendarProviderTests.dinner.calendar,
            title: "Lunch",
            timing: CalendarProviderTests.dinner.timing,
            location: nil,
            notes: nil,
            url: nil,
            repeats: nil,
            occurrenceMs: nil,
            isDetached: false,
            guestCount: 0,
            modifiedMs: nil
        )
        let stored = calendar.stored
        let run = try await run(Self.delete, calendar: calendar, asker: RecordingAsker(answer: nil) { stored.replace(moved) })

        #expect(run.output.hasPrefix("receptor: failed: The event changed while the owner was asked. Nothing was done."))
        #expect(calendar.stored.item == moved)
    }

    @Test func readOnlyAndAnAgentGivenOnlyReadingAreRefusedWithoutAsking() async throws {
        let calendar = buildCalendar()
        let readOnly = try await run(Self.delete, calendar: calendar, mode: .readOnly)
        let readingOnly = try await run(Self.delete, calendar: calendar, mode: .fullAccess, canAskToChange: false)

        #expect(readOnly.output.hasPrefix("receptor: read-only:"))
        #expect(readingOnly.output.hasPrefix("receptor: ability-off: Claude may read Calendar but not ask to change it."))
        #expect(readOnly.asker.lines.isEmpty && readingOnly.asker.lines.isEmpty)
        #expect(calendar.stored.writeCount == 0)
    }

    @Test(arguments: [IosAccess.limited, .denied, .restricted, .notAsked])
    func contactsNeedFullAccessBeforeTheOwnerIsAsked(access: IosAccess) async throws {
        let run = try await run(["contacts", "edit", "A1", "--org", "Zeta"], calendar: buildCalendar(), contactsAccess: access)

        #expect(run.output.hasPrefix("receptor: unavailable:"))
        #expect(run.asker.lines.isEmpty)
    }
}
