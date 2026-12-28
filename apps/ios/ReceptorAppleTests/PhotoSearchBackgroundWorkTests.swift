import Foundation
import ReceptorCore
import Synchronization
import Testing
@testable import Receptor

private final class RecordingPhotoScheduler: PhotoBackgroundScheduling {
    enum Event: Equatable, Sendable {
        case submit(Int)
        case cancel
    }

    private let scheduleChanges = Mutex<[Bool]>([])
    var changes: [Bool] { scheduleChanges.withLock { $0 } }

    func recordScheduleChange(_ shouldSchedule: Bool) {
        scheduleChanges.withLock { $0.append(shouldSchedule) }
    }

    private let events = Mutex<[Event]>([])
    var recorded: [Event] { events.withLock { $0 } }

    func cancel(identifier: String) {
        #expect(identifier == PhotoSearchBackgroundWork.processingTaskIdentifier)
        events.withLock { $0.append(.cancel) }
    }

    func submit(identifier: String, earliestBeginDate: Date) {
        #expect(identifier == PhotoSearchBackgroundWork.processingTaskIdentifier)
        let seconds = Int(earliestBeginDate.timeIntervalSinceNow.rounded())
        events.withLock { $0.append(.submit(seconds)) }
    }
}

struct PhotoSearchBackgroundWorkTests {
    @Test func ownerChangesScheduleOnlyPendingDeletionsUntilPhotosIsEnabledAgain() async throws {
        let fixture = PhotoSearchFixture()
        let scheduler = RecordingPhotoScheduler()
        let index = PhotoSearchIndex(
            settingsStore: fixture.settingsStore, storage: fixture.storage, library: fixture.library,
            analyzer: fixture.analyzer, networkCheck: fixture.network, clock: AdvancingClock(),
            isPhotosEnabled: { fixture.settingsStore.photosEnabled.withLock { $0 } },
            onScheduleChanged: { scheduler.recordScheduleChange($0) }
        )
        fixture.settingsStore.photosEnabled.withLock { $0 = false }
        await index.handlePhotosEnabledChanged(false)
        _ = try await index.setSwitch(.text, isOn: false)
        fixture.storage.state.withLock { $0.failDelete = true }
        try await index.clearAll()
        await index.handlePhotosEnabledChanged(false)
        fixture.storage.state.withLock { $0.failDelete = false }
        #expect(await index.retryPendingDeletion())
        try await index.clearAll()
        fixture.settingsStore.photosEnabled.withLock { $0 = true }
        await index.handlePhotosEnabledChanged(true)
        #expect(scheduler.changes == [false, false, true, true, false, false, true])
    }

    @Test func photosOffStopsScansAndDownloadsWithoutClearingTheIndex() async {
        let fixture = PhotoSearchFixture()
        fixture.analyzer.state.withLock { $0.cloud = true }
        await fixture.update(background: false)
        let rows = fixture.storage.snapshot.rows
        #expect(rows["p0"]?.labels?.first?.text == "Cat")
        fixture.settingsStore.photosEnabled.withLock { $0 = false }
        await fixture.index.handlePhotosEnabledChanged(false)
        let scheduler = RecordingPhotoScheduler()
        let work = PhotoSearchBackgroundWork(index: fixture.index, scheduler: scheduler)
        await work.syncCurrentSchedule()
        await work.handleBackgroundRun { false }
        #expect(scheduler.recorded == [.cancel, .cancel])
        #expect(await fixture.update() == .complete)
        fixture.library.state.withLock { $0.access = .denied }
        #expect(await fixture.update(background: false) == .complete)
        #expect(fixture.library.snapshot.scans == 1)
        #expect(fixture.analyzer.snapshot.downloads == [false])
        #expect(fixture.storage.snapshot.rows == rows)
    }

    @Test func photosOffStillRetriesDeletionThenCancelsProcessing() async throws {
        let fixture = PhotoSearchFixture()
        await fixture.update()
        fixture.settingsStore.photosEnabled.withLock { $0 = false }
        fixture.storage.state.withLock { $0.failDelete = true }
        let result = try await fixture.index.setSwitch(.text, isOn: false)
        #expect(result.isDeletionPending)
        fixture.storage.state.withLock { $0.failDelete = false }
        let scheduler = RecordingPhotoScheduler()
        let work = PhotoSearchBackgroundWork(index: fixture.index, scheduler: scheduler)
        await work.handleBackgroundRun { false }
        #expect(scheduler.recorded == [.submit(900), .cancel])
        #expect(fixture.settingsStore.readFile().pendingDeletion == .none)
        #expect(fixture.storage.findRow(id: "p0")?.recognizedText == nil)
        #expect(fixture.storage.findRow(id: "p0")?.labels?.first?.text == "Cat")
        #expect(fixture.library.snapshot.scans == 1)
    }

    @Test func turningPhotosOffDuringAnalysisCancelsAndDiscardsTheResult() async {
        let fixture = PhotoSearchFixture(count: 2)
        let scheduler = RecordingPhotoScheduler()
        let work = PhotoSearchBackgroundWork(index: fixture.index, scheduler: scheduler)
        fixture.analyzer.state.withLock {
            $0.onAnalyze = { [store = fixture.settingsStore, index = fixture.index] in
                store.photosEnabled.withLock { $0 = false }
                await index.handlePhotosEnabledChanged(false)
                #expect(Task.isCancelled)
            }
        }
        await work.handleBackgroundRun { false }
        #expect(scheduler.recorded == [.submit(900), .cancel])
        #expect(fixture.analyzer.snapshot.ids == ["p1"])
        #expect(fixture.storage.snapshot.rows.isEmpty)
        #expect(!fixture.storage.isFullScanComplete())
    }

    @Test func expirationAndCompletionAnswerTheSchedulerOnce() async {
        let answers = Mutex<[Bool]>([])
        let run = ProcessingRun { success in answers.withLock { $0.append(success) } }
        await withTaskGroup(of: Void.self) { group in
            group.addTask { run.expire() }
            group.addTask { run.complete(success: true) }
            group.addTask { run.expire() }
        }
        let recorded = answers.withLock { $0 }
        #expect(recorded.count == 1)
    }

    @Test func repeatedExpirationReportsFailureOnlyOnce() {
        let answers = Mutex<[Bool]>([])
        let run = ProcessingRun { success in answers.withLock { $0.append(success) } }
        run.expire()
        run.expire()
        run.complete(success: true)
        let recorded = answers.withLock { $0 }
        #expect(recorded == [false])
    }

    @Test func lastSwitchSchedulesFailedDeletionAndStartupRetryCancelsAfterSuccess() async throws {
        let fixture = PhotoSearchFixture()
        let scheduler = RecordingPhotoScheduler()
        let index = PhotoSearchIndex(
            settingsStore: fixture.settingsStore, storage: fixture.storage, library: fixture.library,
            analyzer: fixture.analyzer, networkCheck: fixture.network, clock: AdvancingClock(),
            onScheduleChanged: { scheduler.recordScheduleChange($0) }
        )
        _ = try await index.setSwitch(.subject, isOn: false)
        fixture.storage.state.withLock { $0.failDelete = true }
        _ = try await index.setSwitch(.text, isOn: false)
        #expect(await index.retryPendingDeletion() == false)
        fixture.storage.state.withLock { $0.failDelete = false }
        #expect(await index.retryPendingDeletion())
        #expect(scheduler.changes == [true, true, true, false])
    }

    @Test func pendingDeletionKeepsRetryingWithBothSwitchesOffUntilCleared() async throws {
        let fixture = PhotoSearchFixture()
        await fixture.update()
        let scheduler = RecordingPhotoScheduler()
        let work = PhotoSearchBackgroundWork(index: fixture.index, scheduler: scheduler)
        _ = try await fixture.index.setSwitch(.text, isOn: false)
        fixture.storage.state.withLock { $0.failDelete = true }
        let result = try await fixture.index.setSwitch(.subject, isOn: false)
        #expect(!result.settings.isAnyOn)
        #expect(result.isDeletionPending)
        #expect(fixture.settingsStore.readFile().pendingDeletion.clearAll)
        await work.handleBackgroundRun { false }
        #expect(scheduler.recorded == [.submit(900), .submit(900)])
        #expect(fixture.storage.sizeBytes() == 1)
        #expect(await fixture.update() == .workRemaining)
        fixture.storage.state.withLock { $0.failDelete = false }
        await work.handleBackgroundRun { false }
        #expect(scheduler.recorded == [.submit(900), .submit(900), .submit(900), .cancel])
        #expect(fixture.storage.sizeBytes() == 0)
        #expect(fixture.settingsStore.readFile().pendingDeletion == .none)
        #expect(await fixture.update() == .complete)
    }

    @Test func expiredRunAlreadyHasAReplacementBeforeCheckingCancellation() async {
        let fixture = PhotoSearchFixture()
        let scheduler = RecordingPhotoScheduler()
        let work = PhotoSearchBackgroundWork(index: fixture.index, scheduler: scheduler)
        await work.handleBackgroundRun {
            #expect(scheduler.recorded == [.submit(900)])
            return true
        }
        #expect(scheduler.recorded == [.submit(900), .submit(900)])
        #expect(fixture.analyzer.snapshot.ids.isEmpty)
    }

    @Test func expirationDuringAnalysisKeepsTheEarlyRetryAndDiscardsTheResult() async {
        let fixture = PhotoSearchFixture()
        let scheduler = RecordingPhotoScheduler()
        let work = PhotoSearchBackgroundWork(index: fixture.index, scheduler: scheduler)
        fixture.analyzer.state.withLock {
            $0.onAnalyze = { #expect(scheduler.recorded == [.submit(900)]) }
        }
        await work.handleBackgroundRun { !fixture.analyzer.snapshot.ids.isEmpty }
        #expect(scheduler.recorded == [.submit(900), .submit(900)])
        #expect(fixture.storage.snapshot.rows.isEmpty)
        #expect(fixture.storage.findChangeTokenData() == nil)
    }

    @Test func completionAndCloudOrPreviewDelaysKeepTheChainAlive() async {
        let cases: [PhotoSkipReason?] = [nil, .inCloud, .previewUnavailable, .temporaryFailure]
        for skip in cases {
            let fixture = PhotoSearchFixture()
            let scheduler = RecordingPhotoScheduler()
            let work = PhotoSearchBackgroundWork(index: fixture.index, scheduler: scheduler)
            fixture.analyzer.state.withLock {
                $0.skip = skip
                $0.onAnalyze = { #expect(scheduler.recorded == [.submit(900)]) }
            }
            await work.handleBackgroundRun { false }
            #expect(scheduler.recorded == [.submit(900), .submit(skip == .temporaryFailure ? 900 : 21_600)])
            #expect(fixture.analyzer.snapshot.background == [true])
            #expect(fixture.storage.isFullScanComplete() == (skip == nil))
            #expect(fixture.storage.findChangeTokenData() == (skip == nil ? Data([1]) : nil))
        }
    }

    @Test func disablingBothSwitchesDuringWorkCancelsTheReplacementAndFutureRuns() async throws {
        let fixture = PhotoSearchFixture()
        let scheduler = RecordingPhotoScheduler()
        let work = PhotoSearchBackgroundWork(index: fixture.index, scheduler: scheduler)
        _ = try await fixture.index.setSwitch(.text, isOn: false)
        fixture.analyzer.state.withLock {
            $0.onAnalyze = { [index = fixture.index] in
                do { _ = try await index.setSwitch(.subject, isOn: false) }
                catch { Issue.record("Could not disable subject search") }
            }
        }
        await work.handleBackgroundRun { false }
        await work.handleBackgroundRun { false }
        #expect(scheduler.recorded == [.submit(900), .cancel, .cancel])
        #expect(fixture.analyzer.snapshot.ids == ["p0"])
    }

    @Test func foregroundIndexingLeavesPartialCloudWorkForALaterRun() async {
        let fixture = PhotoSearchFixture()
        fixture.analyzer.state.withLock { $0.cloud = true }
        let outcome = await fixture.update(background: false)
        #expect(outcome == .waitingOnCloudOrPreview)
        #expect(fixture.analyzer.snapshot.background == [false])
        #expect(!fixture.storage.isFullScanComplete())
        #expect(fixture.storage.findChangeTokenData() == nil)
    }

    @Test func unavailableAccessWaitsForTheLaterRun() async {
        for access in [IosAccess.denied, .restricted, .notAsked] {
            let fixture = PhotoSearchFixture()
            fixture.library.state.withLock { $0.access = access }
            let outcome = await fixture.update()
            #expect(outcome == .complete)
            #expect(fixture.analyzer.snapshot.ids.isEmpty)
        }
    }

    @Test func foregroundRestartWaitsForActiveAnalysisToFinishBeforeIndexing() async throws {
        let fixture = PhotoSearchFixture(enabled: false)
        _ = try await fixture.index.setSwitch(.text, isOn: true)
        let entered = Mutex(false)
        let release = Mutex(false)
        fixture.analyzer.state.withLock {
            $0.onAnalyze = {
                let first = entered.withLock { seen in
                    guard !seen else { return false }
                    seen = true
                    return true
                }
                guard first else { return }
                while !release.withLock({ $0 }) { await Task.yield() }
            }
        }
        let work = PhotoSearchBackgroundWork(index: fixture.index, scheduler: RecordingPhotoScheduler(), isAppActive: { true })
        work.startForegroundWork()
        for _ in 0..<2_000 where !entered.withLock({ $0 }) { try await Task.sleep(for: .milliseconds(1)) }
        #expect(entered.withLock { $0 })
        _ = try await fixture.index.setSwitch(.subject, isOn: true)
        work.startForegroundWork()
        try await Task.sleep(for: .milliseconds(25))
        release.withLock { $0 = true }
        for _ in 0..<400 where !fixture.storage.isFullScanComplete() { try await Task.sleep(for: .milliseconds(5)) }
        #expect(fixture.storage.isFullScanComplete())
        #expect(fixture.storage.findRow(id: "p0")?.labels?.first?.text == "Cat")
        #expect(fixture.storage.findRow(id: "p0")?.recognizedText == "sale today")
    }

    @Test func foregroundWorkSkipsIndexingWhileAppIsInBackground() async throws {
        let fixture = PhotoSearchFixture()
        let work = PhotoSearchBackgroundWork(index: fixture.index, scheduler: RecordingPhotoScheduler(), isAppActive: { false })
        work.startForegroundWork()
        try await Task.sleep(for: .milliseconds(40))
        #expect(fixture.analyzer.snapshot.ids.isEmpty)
        #expect(!fixture.storage.isFullScanComplete())
    }
}
