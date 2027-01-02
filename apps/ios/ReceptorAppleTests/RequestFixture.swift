import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

final class UsedAbilities: @unchecked Sendable {
    private let lock = NSLock()
    private var used: [IosAbility] = []

    var all: [IosAbility] { lock.withLock { used } }

    func append(_ use: AgentUse) {
        lock.withLock { used += [use.ability].compactMap { $0 } }
    }
}

@MainActor
final class RequestFixture {
    let uses = UsedAbilities()
    let sharing: FileSendFixture
    let calendar: FakeCalendarSource
    let health: HealthFake
    let camera = CameraFixture()
    let notices = FakeNoticeCentre()
    let model: OwnerModel
    let sessions = AgentSessions(instanceId: "instance")
    var grant = "g"
    let host: ReceptorOnlyToolHost
    private let agentName: String

    init(
        agentName: String = "Claude",
        mode: AgentMode = .askMeFirst,
        events: [CalendarEvent] = [],
        photo: PhotoOriginal = .missing,
        access: FakeAccess = FakeAccess(.granted),
        clock: any Clock = FixedClock(nowValueMs: SharedFilesFixture.nowMs)
    ) throws {
        self.agentName = agentName
        sharing = try FileSendFixture(photo: photo, access: access)
        calendar = FakeCalendarSource(access: access, events: events)
        let folder = sharing.fixture.temporary.folder
        let store = FileOwnerStore(folder: folder)
        #expect(store.save(OwnerFixture.buildState(mode: mode)))
        model = OwnerModel(
            ownerStore: store,
            oauthStore: InMemoryOAuthStore(),
            audit: sharing.fixture.audit,
            biometric: CountingBiometric(),
            clock: clock,
            status: FileStatusPublisher(folder: folder)
        )
        model.cameraPreview = camera.preview
        let asker = OwnerAskFlow(model: model, clock: clock, ids: SystemIds.shared)
        health = HealthFake(
            access: access.find() == .notAsked ? .notAsked : .asked,
            afterAsk: .asked,
            onAsk: { _ = access.ask() }
        )
        let environment = sharing.fixture.environment
        let readMarks = ReadMarks(sessions: sessions, clock: clock)
        host = ReceptorOnlyToolHost(
            commandRunner: AppCommandRunner(
                ownerStore: store,
                audit: sharing.fixture.audit,
                references: sharing.references,
                clock: clock,
                providers: [
                    sharing.share,
                    camera.buildProvider(readOwnerState: { store.find() }),
                    NotifPostProvider(
                        centre: notices,
                        quota: AgentNoticeQuota(audit: sharing.fixture.audit, clock: clock),
                        ids: SystemIds.shared,
                        environment: environment
                    ),
                    PhotosSaveProvider(environment: environment, askPermission: { .denied }),
                    HealthProvider(source: health, environment: environment),
                    ContactsProvider(source: FakeContactsSource(access: FakeAccess(.granted), cards: []), environment: environment),
                ],
                changes: ItemChangeProvider(
                    contacts: FakeContactsSource(access: access, cards: []),
                    calendar: calendar,
                    reminders: FakeRemindersSource(access: access, items: []),
                    health: health.buildChangeProvider(),
                    environment: environment,
                    locale: Locale(identifier: "en_AU")
                ),
                model: model,
                asker: asker,
                readMarks: readMarks,
                deviceNoun: "iPhone",
                onUse: { [uses] in uses.append($0) }
            ),
            fileViewer: AppFileViewer(
                camera: camera.preview,
                roots: sharing.fixture.roots,
                readOwnerState: { store.find() },
                audit: sharing.fixture.audit,
                references: sharing.references,
                clock: clock,
                asker: asker,
                onUse: { [uses] in uses.append($0) }
            ),
            readMarks: readMarks
        )
    }

    func delete() {
        camera.preview.cancel()
        sharing.fixture.delete()
    }

    func askToRun(_ line: String, isApproved: Bool = false) async throws -> CommandAsk {
        let (request, reply) = try await call(.exec, ["cmd": .string(line)]) { isApproved }
        return try #require(request, "The command was refused: \(String(describing: reply.structured))")
    }

    func askToView(_ path: String, options: [String: JsonValue] = [:]) async throws -> CommandAsk {
        let (request, reply) = try await view(path, options: options) { false }
        return try #require(request, "The view was refused: \(reply.content)")
    }

    func view(
        _ path: String,
        options: [String: JsonValue] = [:],
        answer: () throws -> Bool
    ) async throws -> (request: CommandAsk?, reply: ToolResult) {
        try await call(.view, options.merging(["path": .string(path)]) { $1 }, answer: answer)
    }

    func run(
        _ line: String,
        expecting proof: OwnerProof = .proven,
        answer: () throws -> Bool
    ) async throws -> (request: CommandAsk?, reply: ToolResult) {
        try await call(.exec, ["cmd": .string(line)], expecting: proof, answer: answer)
    }

    func listAuditDetails() -> [String] {
        sharing.fixture.audit.recent(limit: 100).map(\.detail)
    }

    private func call(
        _ tool: McpToolName,
        _ arguments: [String: JsonValue],
        expecting proof: OwnerProof = .proven,
        answer: () throws -> Bool
    ) async throws -> (request: CommandAsk?, reply: ToolResult) {
        let principal = Principal(connectionId: "c1", clientId: "client", clientName: agentName, grant: grant, execMode: .receptor)
        let context = ToolContext(principal: principal, clientName: agentName, progress: { _ in })
        var reply: ToolResult?
        let host = self.host
        let call = Task { reply = try await host.call(name: tool.rawValue, arguments: arguments, context: context) }
        while model.pendingAsk == nil, reply == nil {
            await Task.yield()
        }
        let request = model.pendingAsk
        if let request {
            if try answer() {
                #expect(await model.approvePendingAsk(id: request.id) == proof)
            } else {
                model.declinePendingAsk(id: request.id)
            }
        }
        try await call.value
        return (request, try #require(reply))
    }
}
