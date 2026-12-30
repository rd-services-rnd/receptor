import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

@MainActor
struct PretendPhone {
    struct Output {
        let text: String
        let exitCode: ExitCode

        var notes: [String] {
            text.split(separator: "\n").map(String.init).filter { $0.hasPrefix("Note: ") }
        }

        var body: String {
            text.split(separator: "\n").filter { !$0.hasPrefix("Note: ") }.map { $0 + "\n" }.joined()
        }

        func getRow() throws -> String {
            String(try #require(text.split(separator: "\n").first))
        }
    }

    struct Contents {
        var events: [CalendarEvent] = []
        var photoCount = 0
        var steps: [String: Int] = [:]
    }

    static let now = "2026-06-18T19:30:00Z"
    static let nowMs: Int64 = 1_781_811_000_000

    private static let photo = TestImages.buildPng(width: 4032, height: 3024)

    private let runner: AppCommandRunner

    static func run(_ words: [String], setup: PretendSetup, contents: Contents = Contents()) async throws -> Output {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        return try await PretendPhone(setup, contents: contents, folder: temporary.folder).run(words)
    }

    private init(_ setup: PretendSetup, contents: Contents, folder: StorageFolder) throws {
        let clock = FixedClock(nowValueMs: Self.nowMs)
        let environment = CommandEnvironment(files: MemoryOutputFiles(), clock: clock, timeZone: .gmt)
        let store = FileOwnerStore(folder: folder)
        #expect(store.save(OwnerFixture.buildState(device: setup.on, agent: setup.on, mode: .readOnly)))
        let audit = AuditLog(store: InMemoryAuditStore(), clock: clock)
        let sources = Dictionary(uniqueKeysWithValues: IosAbility.allCases.map {
            ($0, FakeAccessSource(fake: FakeAccess(setup.findAccess($0))) as any IosAccessSource)
        })
        let doctor = DoctorProviderTests.build(ProblemFacts(link: .linked, signedOut: [], accessOff: []))
        runner = AppCommandRunner(
            ownerStore: store, audit: audit, references: ActivityReferences.buildInMemory(), clock: clock,
            providers: [
                SkillProvider(),
                AuditProvider(audit: audit, environment: environment),
                HealthProvider(source: HealthFake(), environment: environment),
                DoctorProvider(readFacts: { doctor }, environment: environment),
                StatusProvider(
                    readOwnerState: { store.find() },
                    listConnections: { [OwnerFixture.buildConnection(name: "Claude")] },
                    accessSources: sources, version: "1.0", environment: environment
                ),
                PermissionRequestProvider(
                    store: try Self.buildRequests(setup, folder: folder),
                    usable: UsableAbilities(readOwnerState: { store.find() }, accessSources: sources),
                    ids: SystemIds.build(), audit: audit, onAsked: { _, _ in }, environment: environment
                ),
                CalendarProvider(source: Self.buildCalendar(contents.events), environment: environment),
                MotionProvider(source: FakeMotionSource(steps: contents.steps), environment: environment),
                Self.buildPhotos(setup, count: contents.photoCount, environment: environment),
            ],
            changes: CapabilityProviders.buildChangeProvider(healthOwners: FileHealthOwnerStore(folder: folder)),
            model: OwnerModel(
                ownerStore: store, oauthStore: InMemoryOAuthStore(), audit: audit, biometric: CountingBiometric(),
                clock: clock, status: FileStatusPublisher(folder: folder)
            ),
            asker: RecordingAsker(answer: nil),
            readMarks: ReadMarks(sessions: AgentSessions(instanceId: "instance"), clock: clock),
            deviceNoun: "iPhone"
        )
    }

    private func run(_ words: [String]) async throws -> Output {
        let input = try ExecInput.parse(["cmd": .string("receptor " + words.joined(separator: " "))])
        let result = try await runner.run(argv: words, stdin: nil, input: input, context: OwnerFixture.buildContext())
        let structured = try #require(result.structured)
        return Output(
            text: try #require(structured["output"]?.stringValue),
            exitCode: try #require(structured["exit_code"]?.intValue.flatMap(ExitCode.init(rawValue:)))
        )
    }

    private static func buildRequests(_ setup: PretendSetup, folder: StorageFolder) throws -> VersionedFileStore<PermissionRequestLog> {
        let store = PermissionRequestFixture.buildStore(folder)
        guard !setup.declined.isEmpty else {
            return store
        }
        let request = PermissionRequest(
            id: "declined", connectionId: "c1", abilities: setup.declined,
            words: try RequestWords.parse("to answer you", emptyMessage: ""), askedAtMs: nowMs
        )
        let saved: Void? = store.change { log in
            (log.adding(request, nowMs: nowMs).answering(requestId: request.id, declined: setup.declined, atMs: nowMs), ())
        }
        #expect(saved != nil)
        return store
    }

    private static func buildCalendar(_ events: [CalendarEvent]) -> FakeCalendarSource {
        FakeCalendarSource(access: FakeAccess(.granted), events: events, calendars: [
            CalendarInfo(id: "home", title: "Home", source: "iCloud", isWritable: true),
            CalendarInfo(id: "work", title: "Work", source: "iCloud", isWritable: true),
            CalendarInfo(id: "birthdays", title: "Birthdays", source: "Other", isWritable: false),
        ])
    }

    private static func buildPhotos(_ setup: PretendSetup, count: Int, environment: CommandEnvironment) -> PhotosProvider {
        let photos = PhotoSearchFixture(count: 0, enabled: false)
        photos.library.state.withLock { state in
            state.access = setup.photoAccess
            state.assets = (0..<count).map {
                PhotoLibraryAsset(id: "p\($0)", takenAtMs: nowMs - Int64($0), modifiedMs: nowMs, width: 4032, height: 3024)
            }
        }
        let sheets = PretendSheets()
        return PhotosProvider(
            source: FakePhotosSource(images: ["p0": photo]),
            environment: environment,
            photoSearch: PhotoSearchProvider(index: photos.index, library: photos.library, environment: environment, sheetBuilder: sheets),
            photoSheet: PhotoSheetProvider(builder: sheets, library: photos.library, environment: environment)
        )
    }
}

private struct PretendSheets: PhotoSheetBuilding {
    func build(_ request: PhotoSheetRequest, deadlineMs: Int64) async throws -> PhotoSheetResult {
        let grid = ContactSheetLayout.plan(count: request.photoIds.count, adaptiveColumns: request.adaptiveColumns)
        return PhotoSheetResult(
            jpeg: Data(count: PretendAnswers.pictureBytes), width: grid.widthPx, height: grid.heightPx,
            entries: request.photoIds.enumerated().map { PhotoSheetEntry(number: $0 + 1, id: $1, isMissing: false) },
            timedOutCount: 0
        )
    }
}
