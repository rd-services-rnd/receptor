import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

@MainActor
struct PhotoSearchOwnerActionsTests {
    private let audit = AuditLog(store: InMemoryAuditStore(), clock: AdvancingClock())

    private func model(_ fixture: PhotoSearchFixture, biometric: FakePhotoBiometric) -> PhotoSearchModel {
        let actions = PhotoSearchOwnerActions(index: fixture.index, audit: audit, biometric: biometric)
        return PhotoSearchModel(index: fixture.index, actions: actions)
    }

    @Test func ownerChangesInvalidateScansAndRecordOnlySwitchAndSize() async {
        let fixture = PhotoSearchFixture(enabled: false)
        let owner = PhotoSearchOwnerActions(index: fixture.index, audit: audit, biometric: FakePhotoBiometric(.approved))
        _ = await owner.setSwitch(.text, isOn: true)
        await fixture.update()
        _ = await owner.setSwitch(.subject, isOn: true)
        #expect(!fixture.storage.isFullScanComplete())
        await fixture.update()
        _ = await owner.setSwitch(.text, isOn: false)
        #expect(fixture.storage.findRow(id: "p0")?.recognizedText == nil)
        let cleared = await owner.clearIndex()
        #expect(cleared == .applied(PhotoClearResult(clearedBytes: 1, isDeletionPending: false)))
        #expect(fixture.storage.sizeBytes() == 0)
        let entries = audit.recent(limit: 4)
        #expect(entries.map(\.action) == ["photos.index_clear", "photos.search_off", "photos.search_on", "photos.search_on"])
        #expect(entries.dropFirst().map(\.detail) == ["photo text search", "photo subject search", "photo text search"])
    }

    @Test func searchControlsRemainAvailableForSwitchesOrDataWhenPhotosIsOff() {
        func visible(photos: Bool = false, settings: PhotoSearchSettings = .init(), bytes: Int64 = 0, pending: Bool = false) -> Bool {
            PhotoSearchModel.shouldShowSection(
                isPhotosOnPhone: photos, settings: settings, indexSizeBytes: bytes, hasPendingDeletion: pending
            )
        }
        #expect(!visible())
        #expect(visible(photos: true))
        #expect(visible(settings: .init(isSubjectOn: true)))
        #expect(visible(settings: .init(isTextOn: true)))
        #expect(visible(bytes: 1))
        #expect(visible(pending: true))
    }

    @Test func approvalEnablesOnlyTheRequestedSwitchAndRecordsIt() async {
        let fixture = PhotoSearchFixture(enabled: false)
        let proof = FakePhotoBiometric(.approved)
        let owner = model(fixture, biometric: proof)
        await owner.setSwitch(.subject, isOn: true, biometry: .faceId)
        #expect(owner.settings == PhotoSearchSettings(isSubjectOn: true))
        await owner.setSwitch(.text, isOn: true, biometry: .faceId)
        #expect(owner.settings == PhotoSearchSettings(isSubjectOn: true, isTextOn: true))
        #expect(owner.errorMessage == nil)
        #expect(!owner.isBusy)
        #expect(proof.reasons == ["Turn on photo subject search", "Turn on photo text search"])
        let entries = audit.recent(limit: 3)
        #expect(entries.map(\.action) == ["photos.search_on", "photos.search_on"])
        #expect(entries.map(\.detail) == ["photo text search", "photo subject search"])
    }

    @Test func unprovenChangesLeaveNoActivityAndCancellationIsSilent() async {
        for outcome in [BiometricOutcome.cancelled, .unavailable(.notEnrolled), .failed] {
            let fixture = PhotoSearchFixture(enabled: false)
            let proof = FakePhotoBiometric(outcome)
            let owner = model(fixture, biometric: proof)
            await owner.setSwitch(.text, isOn: true, biometry: .faceId)
            #expect(proof.reasons == ["Turn on photo text search"])
            #expect(fixture.settingsStore.readFile() == .empty)
            #expect(audit.recent(limit: 1).isEmpty)
            #expect(owner.errorMessage == ProofMessage.find(.notProven(outcome), biometry: .faceId))
            #expect((owner.errorMessage == nil) == (outcome == .cancelled))
            #expect(!owner.isBusy)
        }
    }

    @Test func disablingWithoutProofDeletesOnlyTheRequestedData() async {
        let fixture = PhotoSearchFixture()
        await fixture.update()
        fixture.storage.saveRow(IndexedPhoto(id: "orphan", recognizedText: "old", textRevision: "1"))
        let proof = FakePhotoBiometric(.failed)
        let owner = model(fixture, biometric: proof)
        await owner.setSwitch(.text, isOn: false, biometry: .faceId)
        #expect(owner.settings == PhotoSearchSettings(isSubjectOn: true))
        #expect(owner.indexSizeBytes == 1)
        #expect(!owner.hasPendingDeletion)
        #expect(proof.reasons.isEmpty)
        #expect(fixture.storage.findRow(id: "orphan") == nil)
        #expect(fixture.storage.findRow(id: "p0")?.recognizedText == nil)
        #expect(fixture.storage.findRow(id: "p0")?.labels?.first?.text == "Cat")
        #expect(audit.recent(limit: 2).map(\.action) == ["photos.search_off"])
    }

    @Test func failedSwitchDeletionSurvivesRestartAndBlocksIndexedReads() async throws {
        let fixture = PhotoSearchFixture()
        await fixture.update()
        let reads = fixture.storage.snapshot.reads
        fixture.storage.state.withLock { $0.failDelete = true }
        let owner = model(fixture, biometric: FakePhotoBiometric(.failed))
        await owner.setSwitch(.text, isOn: false, biometry: .faceId)
        #expect(owner.settings == PhotoSearchSettings(isSubjectOn: true))
        #expect(owner.hasPendingDeletion)
        #expect(owner.errorMessage == "Receptor couldn't delete saved search data yet. It will try again.")
        #expect(audit.recent(limit: 2).map(\.action) == ["photos.search_off"])
        #expect(fixture.settingsStore.readFile().pendingDeletion.switches == [.text])
        let result = try await fixture.search("--subject", "cat")
        #expect(result.problem == .refused(Reasons.fail(
            .unavailable, "Saved photo search data is waiting to be cleared. Try again later."
        )))
        #expect(fixture.storage.snapshot.reads == reads)
        let dates = try await fixture.search("--fields", "id")
        #expect(dates.output.hasPrefix("id\np0\n"))
        let restarted = PhotoSearchIndex(
            settingsStore: fixture.settingsStore, storage: fixture.storage, library: fixture.library,
            analyzer: fixture.analyzer, networkCheck: fixture.network, clock: AdvancingClock()
        )
        #expect(await restarted.hasPendingDeletion())
        #expect(await restarted.readSettings() == PhotoSearchSettings(isSubjectOn: true))
        #expect(await restarted.retryPendingDeletion() == false)
        #expect(fixture.storage.findRow(id: "p0")?.recognizedText == "sale today")
        fixture.storage.state.withLock { $0.failDelete = false }
        #expect(await restarted.retryPendingDeletion())
        #expect(fixture.settingsStore.readFile().pendingDeletion == .none)
        #expect(fixture.storage.findRow(id: "p0")?.recognizedText == nil)
        #expect(!fixture.storage.isFullScanComplete())
    }

    @Test func reEnablingCannotRestorePendingTextAndSearchRetriesBeforeReading() async throws {
        for stillFailing in [true, false] {
            let fixture = PhotoSearchFixture()
            await fixture.update()
            let owner = model(fixture, biometric: FakePhotoBiometric(.approved))
            fixture.storage.state.withLock { $0.failDelete = true }
            await owner.setSwitch(.text, isOn: false, biometry: .faceId)
            fixture.storage.state.withLock { $0.failDelete = stillFailing }
            await owner.setSwitch(.text, isOn: true, biometry: .faceId)
            #expect(owner.settings.isTextOn)
            #expect(owner.hasPendingDeletion == stillFailing)
            if stillFailing {
                let refused = try await fixture.search("--text", "sale")
                #expect(refused.problem != nil)
                #expect(fixture.settingsStore.readFile().pendingDeletion.switches == [.text])
            } else {
                #expect(fixture.storage.findRow(id: "p0")?.recognizedText == nil)
            }
            fixture.storage.state.withLock { $0.failDelete = false }
            fixture.analyzer.state.withLock { $0.text = "new text" }
            let result = try await fixture.search("--text", "sale")
            #expect(result.output == "(none)\n")
            #expect(fixture.storage.findRow(id: "p0")?.recognizedText == "new text")
            #expect(fixture.settingsStore.readFile().pendingDeletion == .none)
        }
    }

    @Test func lockedClearRecordsTheRequestAndRetriesAfterUnlock() async throws {
        let fixture = PhotoSearchFixture()
        await fixture.update()
        let reads = fixture.storage.snapshot.reads
        let proof = FakePhotoBiometric(.failed)
        let owner = model(fixture, biometric: proof)
        fixture.storage.state.withLock { $0.locked = true }
        await owner.clearIndex()
        #expect(owner.hasPendingDeletion)
        #expect(owner.errorMessage == PhotoSearchCopy.deleteFailedMessage)
        #expect(owner.indexSizeBytes == 1)
        #expect(fixture.settingsStore.readFile().pendingDeletion.clearAll)
        #expect(proof.reasons.isEmpty)
        let entries = audit.recent(limit: 2)
        #expect(entries.map(\.action) == ["photos.index_clear"])
        #expect(entries.first?.detail == ByteCountFormatter.string(fromByteCount: 1, countStyle: .file))
        let result = try await fixture.search("--text", "sale")
        #expect(result.problem == .refused(Reasons.fail(
            .locked, "The phone is locked and the photo search index isn't available yet.", hint: "Try again after unlocking the phone."
        )))
        #expect(fixture.storage.snapshot.reads == reads)
        fixture.storage.state.withLock { $0.locked = false }
        #expect(await fixture.index.retryPendingDeletion())
        await owner.refresh()
        #expect(!owner.hasPendingDeletion)
        #expect(owner.errorMessage == nil)
        #expect(owner.indexSizeBytes == 0)
        #expect(owner.settings.isAnyOn)
        #expect(audit.recent(limit: 2).count == 1)
    }

    @Test func failedSettingsWritesLeaveRowsAndActivityUntouched() async {
        let fixture = PhotoSearchFixture()
        await fixture.update()
        let owner = model(fixture, biometric: FakePhotoBiometric(.approved))
        await owner.refresh()
        fixture.settingsStore.failSave.withLock { $0 = true }
        await owner.setSwitch(.text, isOn: false, biometry: .faceId)
        #expect(owner.errorMessage == "That didn't work. Nothing changed. Try again.")
        #expect(fixture.settingsStore.read().isTextOn)
        await owner.clearIndex()
        #expect(owner.errorMessage == PhotoSearchCopy.saveFailedMessage)
        #expect(fixture.storage.sizeBytes() == 1)
        #expect(fixture.settingsStore.readFile().pendingDeletion == .none)
        #expect(audit.recent(limit: 1).isEmpty)
        #expect(!owner.isBusy)
    }

    @Test func failureToSaveDeletionCompletionStillBlocksReads() async throws {
        let fixture = PhotoSearchFixture()
        fixture.settingsStore.failAcknowledgement.withLock { $0 = true }
        let owner = model(fixture, biometric: FakePhotoBiometric(.approved))
        await owner.clearIndex()
        #expect(owner.hasPendingDeletion)
        #expect(audit.recent(limit: 1).first?.detail == "")
        let result = try await fixture.search("--text", "sale")
        #expect(result.problem != nil)
        #expect(fixture.storage.snapshot.reads == 0)
        fixture.settingsStore.failAcknowledgement.withLock { $0 = false }
        #expect(await fixture.index.retryPendingDeletion())
        #expect(fixture.settingsStore.readFile().pendingDeletion == .none)
    }

    @Test func turningOnAddingSecondAndClearingStartForegroundIndexing() async throws {
        let fixture = PhotoSearchFixture(enabled: false)
        let work = PhotoSearchBackgroundWork(index: fixture.index, isAppActive: { true })
        let owner = PhotoSearchOwnerActions(
            index: fixture.index, audit: audit, biometric: FakePhotoBiometric(.approved),
            onWorkNeeded: { work.startForegroundWork() }
        )
        func waitForFullScan() async throws {
            for _ in 0..<400 where !fixture.storage.isFullScanComplete() { try await Task.sleep(for: .milliseconds(5)) }
            #expect(fixture.storage.isFullScanComplete())
        }
        _ = await owner.setSwitch(.text, isOn: true)
        try await waitForFullScan()
        #expect(fixture.storage.findRow(id: "p0")?.recognizedText == "sale today")
        #expect(fixture.storage.findRow(id: "p0")?.labels == nil)
        _ = await owner.setSwitch(.subject, isOn: true)
        try await waitForFullScan()
        #expect(fixture.storage.findRow(id: "p0")?.labels?.first?.text == "Cat")
        #expect(fixture.storage.findRow(id: "p0")?.recognizedText == "sale today")
        _ = await owner.clearIndex()
        try await waitForFullScan()
        #expect(fixture.storage.findRow(id: "p0")?.labels?.first?.text == "Cat")
        #expect(fixture.storage.findRow(id: "p0")?.recognizedText == "sale today")
        let countBeforeOffClear = fixture.analyzer.snapshot.ids.count
        _ = await owner.setSwitch(.text, isOn: false)
        _ = await owner.setSwitch(.subject, isOn: false)
        _ = await owner.clearIndex()
        try await Task.sleep(for: .milliseconds(30))
        #expect(fixture.analyzer.snapshot.ids.count == countBeforeOffClear)
        #expect(fixture.storage.snapshot.rows.isEmpty)
    }
}
