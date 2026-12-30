import Foundation
import Observation
import ReceptorCore

struct DeviceReading: Equatable, Sendable {
    let facts: ProblemFacts
    let canTell: Bool
}

@MainActor
@Observable
final class OwnerProblems {
    private struct NoticeChanges {
        let cancelled: Set<ProblemConcern>
        let cleared: Set<ProblemConcern>
        let notices: [ProblemNotice]
        let planned: ProblemRecord
    }

    private(set) var facts = ProblemFacts.none
    private(set) var noticePermission: NoticePermission?
    private(set) var homeOpenings = 0
    private var file: ProblemsFile
    @ObservationIgnored var readDevice: (@MainActor () async -> DeviceReading)?
    @ObservationIgnored private let store: VersionedFileStore<ProblemsFile>
    @ObservationIgnored private let notifier: ProblemNotifier
    @ObservationIgnored private let clock: any Clock
    @ObservationIgnored private let verifyActivity: @Sendable () -> AuditVerification
    @ObservationIgnored private var posting: Task<Void, Never>?
    @ObservationIgnored private var activityCheck: Task<Void, Never>?
    @ObservationIgnored private var resetWait: Task<Void, Never>?

    init(
        store: VersionedFileStore<ProblemsFile>,
        notifier: ProblemNotifier,
        clock: any Clock,
        verifyActivity: @escaping @Sendable () -> AuditVerification
    ) {
        self.store = store
        self.notifier = notifier
        self.clock = clock
        self.verifyActivity = verifyActivity
        file = store.find()
    }

    func isDismissed(_ problem: OwnerProblem) -> Bool {
        file.record.dismissed.contains(problem)
    }

    func check() async {
        guard let reading = await readDevice?() else {
            return
        }
        await post(update(reading))
        noticePermission = await notifier.findPermission()
        startActivityCheckIfDue()
    }

    func turnOnNotices(with notifier: RequestNotifier?) async {
        await notifier?.askPermissionIfUndecided()
        await check()
        answerNoticesOffer()
    }

    var isNoticesOfferDue: Bool {
        guard let noticePermission else { return false }
        return noticePermission != .allowed && file.noticesAnsweredAtMs == nil
    }

    func answerNoticesOffer() {
        _ = save(file.with(noticesAnsweredAtMs: clock.nowMs()))
    }

    func checkSoon() {
        Task { await check() }
    }

    func dismiss(_ problem: OwnerProblem) async {
        var tracker = ProblemTracker(record: file.record)
        tracker.dismiss(problem)
        _ = save(file.with(record: tracker.record))
        await post(NoticeChanges(cancelled: [problem.concern], cleared: [problem.concern], notices: [], planned: tracker.record))
        await check()
    }

    func recordUsageLimit(_ limit: GatewayUsageLimit) async {
        guard let pause = UsagePause.find(limit, nowMs: clock.nowMs()) else {
            AppLog.record(.usageLimitUnreadable)
            return
        }
        await check()
        _ = save(file.with(usagePause: pause))
        await check()
    }

    func openHome() {
        homeOpenings += 1
    }

    private func update(_ reading: DeviceReading) -> NoticeChanges {
        let nowMs = clock.nowMs()
        facts = reading.facts.with(file, nowMs: nowMs)
        waitForUsageReset(nowMs: nowMs)
        var tracker = ProblemTracker(record: file.record)
        let plan = tracker.update(facts.toReading(lastUsagePause: file.usagePause), canTell: reading.canTell, nowMs: nowMs)
        let notices = ProblemNotice.list(plan.dueAtMs, facts: facts, deviceNoun: DeviceWord.noun)
        let withheld = Set(plan.dueAtMs.keys).subtracting(notices.map(\.concern))
        tracker.unmarkScheduled(withheld)
        guard save(file.with(record: tracker.record)) else {
            let unsaved = Set(plan.dueAtMs.keys)
            tracker.unmarkScheduled(unsaved)
            file = file.with(record: tracker.record)
            return NoticeChanges(
                cancelled: plan.cancelled.union(unsaved), cleared: plan.cleared, notices: [], planned: tracker.record
            )
        }
        return NoticeChanges(
            cancelled: plan.cancelled.union(withheld), cleared: plan.cleared, notices: notices, planned: tracker.record
        )
    }

    private func markScheduled(_ atMs: [ProblemConcern: Int64], planned: ProblemRecord) {
        var tracker = ProblemTracker(record: file.record)
        tracker.markScheduled(atMs, planned: planned)
        _ = save(file.with(record: tracker.record))
    }

    private func save(_ next: ProblemsFile) -> Bool {
        file = next
        return store.find() == next || store.save(next)
    }

    private func post(_ changes: NoticeChanges) async {
        let earlier = posting
        let notifier = notifier
        let current = Task {
            await earlier?.value
            notifier.cancel(changes.cancelled)
            notifier.clear(changes.cleared)
            markScheduled(await notifier.schedule(changes.notices), planned: changes.planned)
        }
        posting = current
        await current.value
    }

    private func waitForUsageReset(nowMs: Int64) {
        resetWait?.cancel()
        guard let resetAtMs = facts.usagePause?.resetAtMs else {
            resetWait = nil
            return
        }
        resetWait = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(resetAtMs - nowMs))
            guard !Task.isCancelled else { return }
            await self?.check()
        }
    }

    private func startActivityCheckIfDue() {
        guard activityCheck == nil, ActivityCheck.isDue(after: file.activityCheck, nowMs: clock.nowMs()) else {
            return
        }
        let verify = verifyActivity
        activityCheck = Task {
            let verification = await Task.detached(priority: .utility) { verify() }.value
            _ = save(file.with(activityCheck: .build(verification, atMs: clock.nowMs())))
            activityCheck = nil
            await check()
        }
    }
}
