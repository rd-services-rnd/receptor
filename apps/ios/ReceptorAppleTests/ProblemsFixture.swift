import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
import UserNotifications
@testable import Receptor

final class FakeNoticeCentre: NoticeCentre, @unchecked Sendable {
    struct Added: Equatable {
        let id: String
        let threadId: String
        let title: String
        let body: String
        var isQuiet = false
        let waitSeconds: TimeInterval?
    }

    private struct Refused: Error {}

    private let lock = NSLock()
    private var permissionValue = NoticePermission.allowed
    private var isAddFailing = false
    private var addedValues: [Added] = []
    private var pendingValues: [String: Added] = [:]
    private var deliveredValues: [String: Added] = [:]

    var added: [Added] { lock.withLock { addedValues } }
    var pending: [String: Added] { lock.withLock { pendingValues } }
    var delivered: [String: Added] { lock.withLock { deliveredValues } }

    func setPermission(_ permission: NoticePermission) {
        lock.withLock { permissionValue = permission }
    }

    func setAddFailing(_ isFailing: Bool) {
        lock.withLock { isAddFailing = isFailing }
    }

    func deliverPending() {
        lock.withLock {
            deliveredValues.merge(pendingValues) { _, new in new }
            pendingValues = [:]
        }
    }

    func requestAuthorization(options: UNAuthorizationOptions) async throws -> Bool {
        lock.withLock { permissionValue == .allowed }
    }

    func findPermission() async -> NoticePermission {
        lock.withLock { permissionValue }
    }

    func add(_ request: UNNotificationRequest) async throws {
        let added = Added(
            id: request.identifier,
            threadId: request.content.threadIdentifier,
            title: request.content.title,
            body: request.content.body,
            isQuiet: request.content.sound == nil && request.content.interruptionLevel == .passive,
            waitSeconds: (request.trigger as? UNTimeIntervalNotificationTrigger)?.timeInterval
        )
        try lock.withLock {
            guard !isAddFailing else { throw Refused() }
            addedValues.append(added)
            pendingValues[added.id] = added
        }
    }

    func removePendingNotificationRequests(withIdentifiers identifiers: [String]) {
        lock.withLock { identifiers.forEach { pendingValues[$0] = nil } }
    }

    func removeDeliveredNotifications(withIdentifiers identifiers: [String]) {
        lock.withLock { identifiers.forEach { deliveredValues[$0] = nil } }
    }
}

@MainActor
final class ProblemsScenario {
    static let startMs: Int64 = 1_700_000_000_000
    static let settleMs = ProblemTracker.settleMs
    static let settleSeconds = TimeInterval(settleMs) / 1000

    let centre = FakeNoticeCentre()
    let clock = MovingClock(startMs: startMs)
    let folder: StorageFolder
    private(set) var problems: OwnerProblems
    var link = LinkReading.linked
    var signedOut: [NamedAgent] = []
    var accessOff: [IosAbility] = []
    var isLowPowerOn = false
    var backgroundRefresh = BackgroundRefresh.on
    var canTell = true
    private let verification: AuditVerification

    init(folder: StorageFolder, verification: AuditVerification = AuditVerification(isOk: true, entries: 0, firstBadSeq: nil)) {
        self.folder = folder
        self.verification = verification
        problems = Self.build(folder: folder, centre: centre, clock: clock, verification: verification)
        connect()
    }

    var notLinkedNotice: FakeNoticeCentre.Added? {
        centre.pending[ProblemNotice.toId(.phoneNotLinked)]
    }

    func restart() async {
        await close()
        problems = Self.build(folder: folder, centre: centre, clock: clock, verification: verification)
        connect()
    }

    private func close() async {
        problems.readDevice = nil
        weak let closing = problems
        problems = Self.build(folder: folder, centre: centre, clock: clock, verification: verification)
        while closing != nil {
            await Task.yield()
        }
    }

    func checkAfter(ms: Int64) async {
        clock.advance(ms: ms)
        await problems.check()
    }

    private func connect() {
        problems.readDevice = { [weak self] in
            guard let self else {
                return DeviceReading(facts: .none, canTell: false)
            }
            return DeviceReading(
                facts: ProblemFacts(
                    link: link,
                    signedOut: signedOut,
                    accessOff: accessOff,
                    isLowPowerOn: isLowPowerOn,
                    backgroundRefresh: backgroundRefresh
                ),
                canTell: canTell
            )
        }
    }

    private static func build(
        folder: StorageFolder,
        centre: FakeNoticeCentre,
        clock: MovingClock,
        verification: AuditVerification
    ) -> OwnerProblems {
        OwnerProblems(
            store: VersionedFileStore(folder: folder, name: .problems, unreadableName: .problemsUnreadable),
            notifier: ProblemNotifier(centre: centre, clock: clock),
            clock: clock,
            verifyActivity: { verification }
        )
    }
}
