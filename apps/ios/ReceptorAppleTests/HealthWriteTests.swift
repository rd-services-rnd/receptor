import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

@MainActor
struct HealthWriteTests {
    private static let write = ["health", "write", "weight", "--id", "w1", "--kg", "82.4"]

    private struct Run {
        let output: String
        let isError: Bool
        let audit: AuditLog
        let asker: RecordingAsker
    }

    private func run(
        _ argv: [String],
        health: HealthFake,
        state: OwnerState,
        answer: CommandFailure? = nil
    ) async throws -> Run {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let clock = FixedClock(nowValueMs: CapabilityFixture.nowMs)
        let store = FileOwnerStore(folder: temporary.folder)
        #expect(store.save(state))
        let audit = AuditLog(store: InMemoryAuditStore(), clock: clock)
        let asker = RecordingAsker(answer: answer)
        let environment = CapabilityFixture.buildEnvironment()
        let runner = AppCommandRunner(
            ownerStore: store,
            audit: audit,
            references: .buildInMemory(),
            clock: clock,
            providers: [HealthProvider(source: health, environment: environment)],
            changes: ItemChangeProvider(
                contacts: FakeContactsSource(access: FakeAccess(.granted), cards: []),
                calendar: FakeCalendarSource(access: FakeAccess(.granted), events: []),
                reminders: FakeRemindersSource(items: []),
                health: health.buildChangeProvider(),
                environment: environment,
                locale: Locale(identifier: "en_AU")
            ),
            model: OwnerModel(
                ownerStore: store,
                oauthStore: InMemoryOAuthStore(),
                audit: audit,
                biometric: CountingBiometric(),
                clock: clock,
                status: FileStatusPublisher(folder: temporary.folder)
            ),
            asker: asker,
            readMarks: ReadMarks(sessions: AgentSessions(instanceId: "instance"), clock: clock),
            deviceNoun: "iPhone"
        )
        let input = try ExecInput.parse(["cmd": .string("receptor " + argv.joined(separator: " "))])
        let result = try await runner.run(argv: argv, stdin: nil, input: input, context: OwnerFixture.buildContext())
        guard case .object(let fields) = result.structured, case .string(let output) = fields["output"] else {
            throw Reasons.fail(.failed, "The reply had no output.")
        }
        return Run(output: output, isError: result.isError, audit: audit, asker: asker)
    }

    @Test(arguments: AgentMode.allCases.filter { $0 != .readOnly })
    func everyModeThatCanWriteAsksWithTheExactValue(mode: AgentMode) async throws {
        let health = HealthFake()
        let run = try await run(Self.write, health: health, state: OwnerFixture.buildState(mode: mode, canAskToChange: true))

        #expect(!run.isError)
        #expect(run.output == "{\"written\":\"weight\",\"id\":\"w1\"}\n")
        #expect(run.asker.changes.count == 1)
        #expect(run.asker.changes.first?.rows.first == .fact(label: "Weight", value: "82.4 kg"))
        #expect(health.entries.map(\.body) == [.weight(kg: 82.4)])
    }

    @Test func anEntrySavedAsThePhoneLocksIsReportedAsSaved() async throws {
        let health = HealthFake(saveState: .savedUntilUnlock)
        let run = try await run(Self.write, health: health, state: OwnerFixture.buildState(canAskToChange: true))

        #expect(!run.isError)
        #expect(run.output == "{\"written\":\"weight\",\"id\":\"w1\",\"note\":\"\(HealthSaveNote.waitsForUnlock)\"}\n")
        #expect(run.audit.recent(limit: 1).first?.outcome == AuditLog.okOutcome)
    }

    @Test func noValueReachesActivityAndTheRequestShowsTheWholeCommand() async throws {
        let run = try await run(Self.write, health: HealthFake(), state: OwnerFixture.buildState(canAskToChange: true))
        let entry = try #require(run.audit.recent(limit: 1).first)

        #expect(entry.action == "health.write")
        #expect(entry.detail == "weight")
        #expect(run.asker.lines == ["receptor health write weight --id w1 --kg 82.4"])
        #expect(run.asker.auditLines == ["receptor health write weight"])
        #expect(run.audit.recent(limit: 100).allSatisfy { !$0.detail.contains("82.4") })
    }

    @Test func aRefusedReadKeepsItsArgumentsOutOfActivity() async throws {
        let argv = ["health", "read", "weight", "--since", "2025-12-01"]
        let run = try await run(argv, health: HealthFake(), state: OwnerFixture.buildState(healthConsent: nil))

        #expect(run.output.hasPrefix("receptor: ability-off:"))
        #expect(run.audit.recent(limit: 1).first?.detail == "receptor health read weight")
    }

    @Test func aDeclinedWriteSavesNothing() async throws {
        let health = HealthFake()
        let run = try await run(
            Self.write,
            health: health,
            state: OwnerFixture.buildState(mode: .fullAccess, canAskToChange: true),
            answer: Reasons.fail(.declined, "No.")
        )

        #expect(run.isError)
        #expect(health.saveCount == 0)
        #expect(run.audit.recent(limit: 1).first?.detail == "weight")
    }

    @Test func readOnlyAReadingAgentAndMissingConsentAreRefusedWithoutAsking() async throws {
        let health = HealthFake()
        for state in [
            OwnerFixture.buildState(mode: .readOnly, canAskToChange: true),
            OwnerFixture.buildState(mode: .fullAccess, canAskToChange: false),
            OwnerFixture.buildState(mode: .fullAccess, canAskToChange: true, healthConsent: nil),
        ] {
            let run = try await run(Self.write, health: health, state: state)
            #expect(run.isError)
            #expect(run.asker.lines.isEmpty)
        }
        #expect(health.saveCount == 0)
    }
}
