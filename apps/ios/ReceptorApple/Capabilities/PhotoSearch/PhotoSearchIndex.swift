import Foundation
import ReceptorCore
import ReceptorProtocol

struct PhotoSwitchResult: Sendable, Equatable {
    let settings: PhotoSearchSettings
    let isDeletionPending: Bool
}

struct PhotoClearResult: Sendable, Equatable {
    let clearedBytes: Int64
    let isDeletionPending: Bool
}

actor PhotoSearchIndex {
    private let settingsStore: any PhotoSearchSettingsStoring
    let storage: any PhotoIndexStoring
    let library: any PhotoSearchLibraryAccessing
    let analyzer: any PhotoAssetAnalyzing
    let networkCheck: any PhotoNetworkChecking
    private let clock: any ReceptorCore.Clock
    private let searchBudgetMs: Int64
    private let isPhotosEnabled: @Sendable () -> Bool
    private let onScheduleChanged: @Sendable (Bool) -> Void
    private(set) var generation = 0
    private(set) var foregroundActive = 0
    private var activeAnalysis: Task<PhotoAnalysisOutcome, Never>?
    private var backgroundActive = false
    private var isBackgroundAnalysis = false

    init(
        settingsStore: any PhotoSearchSettingsStoring, storage: any PhotoIndexStoring,
        library: any PhotoSearchLibraryAccessing, analyzer: any PhotoAssetAnalyzing,
        networkCheck: any PhotoNetworkChecking, clock: any ReceptorCore.Clock,
        searchBudgetMs: Int64 = 15_000, isPhotosEnabled: @escaping @Sendable () -> Bool = { true },
        onScheduleChanged: @escaping @Sendable (Bool) -> Void = { _ in }
    ) {
        self.settingsStore = settingsStore
        self.storage = storage
        self.library = library
        self.analyzer = analyzer
        self.networkCheck = networkCheck
        self.clock = clock
        self.searchBudgetMs = searchBudgetMs
        self.isPhotosEnabled = isPhotosEnabled
        self.onScheduleChanged = onScheduleChanged
    }

    func canIndex() -> Bool { isPhotosEnabled() }

    func handlePhotosEnabledChanged(_ isEnabled: Bool) {
        if !isEnabled { activeAnalysis?.cancel() }
        let file = readSettingsFile()
        onScheduleChanged((file.settings.isAnyOn && isEnabled) || !file.pendingDeletion.isEmpty)
    }

    func readSettingsFile() -> PhotoSearchSettingsFile { settingsStore.readFile() }
    func readSettings() -> PhotoSearchSettings { readSettingsFile().settings }
    func listKnownSubjects() -> [String] { PhotoSubjects.listSortedDistinct(analyzer.listKnownSubjects()) }
    func indexSizeBytes() -> Int64 { storage.sizeBytes() }

    func hasPendingDeletion() -> Bool { !readSettingsFile().pendingDeletion.isEmpty }

    func setSwitch(_ switchKind: PhotoSearchSwitch, isOn: Bool) throws -> PhotoSwitchResult {
        let file = readSettingsFile()
        let settings = file.settings.with(switchKind, isOn: isOn)
        var pending = file.pendingDeletion
        if !isOn {
            pending = settings.isAnyOn ? pending.adding(switchKind) : pending.addingClearAll()
        }
        let next = PhotoSearchSettingsFile(settings: settings, pendingDeletion: pending)
        try saveAndInvalidate(next)
        if isOn && pending.isEmpty { invalidateFullScan() }
        let cleared = flushPendingDeletion(next)
        onScheduleChanged((settings.isAnyOn && isPhotosEnabled()) || !cleared)
        return PhotoSwitchResult(settings: settings, isDeletionPending: !cleared)
    }

    @discardableResult
    func clearAll() throws -> PhotoClearResult {
        let previous = storage.sizeBytes()
        let file = readSettingsFile()
        let next = PhotoSearchSettingsFile(settings: file.settings, pendingDeletion: file.pendingDeletion.addingClearAll())
        try saveAndInvalidate(next)
        let cleared = flushPendingDeletion(next)
        onScheduleChanged((file.settings.isAnyOn && isPhotosEnabled()) || !cleared)
        return PhotoClearResult(clearedBytes: previous, isDeletionPending: !cleared)
    }

    private func saveAndInvalidate(_ file: PhotoSearchSettingsFile) throws {
        guard settingsStore.saveFile(file) else { throw Reasons.fail(.failed, "Couldn't save photo search settings.") }
        generation += 1
        activeAnalysis?.cancel()
    }

    private func invalidateFullScan() {
        do { try storage.setFullScanComplete(false) }
        catch { PhotoSearchLog.record(.indexFailed) }
    }

    @discardableResult
    func retryPendingDeletion() -> Bool {
        let file = readSettingsFile()
        let cleared = flushPendingDeletion(file)
        onScheduleChanged((file.settings.isAnyOn && isPhotosEnabled()) || !cleared)
        return cleared
    }

    func flushPendingDeletionAndReadSettings() -> PhotoSearchSettings? {
        let file = readSettingsFile()
        return flushPendingDeletion(file) ? file.settings : nil
    }

    private func flushPendingDeletion(_ file: PhotoSearchSettingsFile) -> Bool {
        attemptDeletion(file) == .cleared
    }

    private enum DeletionOutcome {
        case cleared, locked, pending
    }

    private func attemptDeletion(_ file: PhotoSearchSettingsFile) -> DeletionOutcome {
        let pending = file.pendingDeletion
        guard !pending.isEmpty else { return .cleared }
        do {
            if pending.clearAll {
                try storage.clearAll()
            } else {
                for kind in pending.switches {
                    try storage.clearSwitchData(kind, otherSwitchOn: file.settings.isAnyOn)
                }
                if file.settings.isAnyOn { invalidateFullScan() }
            }
            guard settingsStore.saveFile(PhotoSearchSettingsFile(settings: file.settings)) else {
                PhotoSearchLog.record(.indexDeletePending)
                return .pending
            }
            return .cleared
        } catch {
            PhotoSearchLog.record(.indexDeletePending)
            return (error as? PhotoIndexStorageError) == .lockedBeforeFirstUnlock ? .locked : .pending
        }
    }

    private func requireDeletionsFlushed(_ requested: PhotoSearchSettings) throws {
        let file = readSettingsFile()
        guard file.settings.allows(requested) else { throw Reasons.fail(.unavailable, "Photo search changed. Try again.") }
        switch attemptDeletion(file) {
        case .cleared: return
        case .locked: throw PhotoIndexStorageError.lockedBeforeFirstUnlock
        case .pending: throw Reasons.fail(.unavailable, "Saved photo search data is waiting to be cleared. Try again later.")
        }
    }

    func search(_ request: PhotoSearchRequest) async throws -> PhotoSearchResult? {
        if isBackgroundAnalysis && (request.subject != nil || request.text != nil) { activeAnalysis?.cancel() }
        foregroundActive += 1
        defer { foregroundActive -= 1 }
        do {
            return try await searchAccessible(request)
        } catch PhotoIndexStorageError.lockedBeforeFirstUnlock {
            throw Reasons.fail(.locked, "The phone is locked and the photo search index isn't available yet.",
                               hint: "Try again after unlocking the phone.")
        }
    }

    private func searchAccessible(_ request: PhotoSearchRequest) async throws -> PhotoSearchResult? {
        let version = generation
        let requested = PhotoSearchSettings(isSubjectOn: request.subject != nil, isTextOn: request.text != nil)
        try requireAccess(requested, version: version)
        let words = try request.subject.map { try PhotoSubjects.requireKnown($0, knownSubjects: listKnownSubjects()) }
        let terms = try request.text.map(PhotoTextSearch.parseQueryTerms)
        let startMs = clock.nowMs()
        guard let assets = library.listAssets(
            albumId: request.albumId, sinceMs: request.sinceMs, untilMs: request.untilMs,
            limit: requested.isAnyOn ? nil : request.limit
        ) else {
            return nil
        }
        var rows: [String: IndexedPhoto] = [:]
        var cloud = Set<String>()
        if requested.isAnyOn {
            try requireDeletionsFlushed(requested)
            rows = try storage.listRows()
            let images = assets.filter {
                $0.isImage && PhotoIndexPlan.isBetween(takenAtMs: $0.takenAtMs, sinceMs: request.sinceMs, untilMs: request.untilMs)
            }
            for asset in PhotoIndexPlan.sortNewestFirst(images) {
                let needs = workNeeded(asset, row: rows[asset.id], settings: requested)
                guard needs.isAnyOn else { continue }
                let remainingMs = searchBudgetMs - (clock.nowMs() - startMs)
                guard remainingMs > 0 else { break }
                try requireAccess(requested, version: version)
                let outcome = await analyze(asset, needs: needs, allowNetwork: false, isBackground: false, timeoutMs: remainingMs)
                try requireAccess(requested, version: version)
                if outcome.isInCloud { cloud.insert(asset.id) }
                if let row = try saveAnalysis(outcome, asset: asset, needs: needs) { rows[asset.id] = row }
            }
        }
        try requireAccess(requested, version: version)
        let accessible: [PhotoLibraryAsset]
        if requested.isAnyOn {
            let permitted = library.listPermittedIds(among: Set(assets.map(\.id)))
            accessible = PhotoIndexPlan.filterAccessible(assets, allowedIds: permitted)
        } else {
            accessible = assets
        }
        let result = PhotoIndexPlan.evaluateSearch(
            accessible: accessible, rows: rows, subjectQueryWords: words, textQueryTerms: terms,
            sinceMs: request.sinceMs, untilMs: request.untilMs, limit: request.limit,
            currentLabellerRevision: analyzer.labellerRevision, currentTextRevision: analyzer.textRevision, inCloudIds: cloud,
            recordFailure: { _ in PhotoSearchLog.record(.textPatternFailed) }
        )
        let hitIds = Set(result.hits.map { $0.photo.id })
        guard library.listPermittedIds(among: hitIds) == hitIds else {
            throw Reasons.fail(.unavailable, "Photo access changed. Try again.")
        }
        if requested.isAnyOn {
            let current = library.listImageAssets(ids: hitIds)
            guard result.hits.allSatisfy({ current[$0.photo.id] == $0.photo }) else {
                throw Reasons.fail(.unavailable, "The photos changed. Try again.")
            }
        }
        try requireAccess(requested, version: version)
        return result
    }

    private func requireAccess(_ requested: PhotoSearchSettings, version: Int) throws {
        try Task.checkCancellation()
        let access = library.findAccess()
        guard access == .granted || access == .limited else { throw IosAccessCheck.buildFailure(.photos, access: access) }
        guard requested.isAnyOn else { return }
        if let failure = readSettings().findRefusal(
            needsSubject: requested.isSubjectOn, needsText: requested.isTextOn, ownerName: AppCommandRunner.ownerName
        ) { throw failure }
        guard generation == version else { throw Reasons.fail(.unavailable, "Photo search changed. Try again.") }
    }

    func workNeeded(_ asset: PhotoLibraryAsset, row: IndexedPhoto?, settings: PhotoSearchSettings) -> PhotoSearchSettings {
        PhotoSearchSettings(
            isSubjectOn: settings.isSubjectOn && PhotoIndexPlan.needsLabels(
                asset, row: row, currentLabellerRevision: analyzer.labellerRevision
            ),
            isTextOn: settings.isTextOn && PhotoIndexPlan.needsText(asset, row: row, currentTextRevision: analyzer.textRevision)
        )
    }

    func analyze(
        _ asset: PhotoLibraryAsset, needs: PhotoSearchSettings, allowNetwork: Bool, isBackground: Bool, timeoutMs: Int64? = nil
    ) async -> PhotoAnalysisOutcome {
        let version = generation
        let started = ContinuousClock.now
        while let pending = activeAnalysis {
            guard !Task.isCancelled, generation == version else { return .skipped(.temporaryFailure) }
            _ = await pending.value
            await Task.yield()
        }
        guard !Task.isCancelled, generation == version, readSettings().allows(needs),
              library.listPermittedIds(among: [asset.id]).contains(asset.id) else { return .skipped(.temporaryFailure) }
        let remaining = timeoutMs.map { Duration.milliseconds($0) - (ContinuousClock.now - started) }
        if let remaining, remaining <= .zero { return .skipped(.temporaryFailure) }
        if timeoutMs == nil && (foregroundActive > 0 || !isPhotosEnabled()) { return .skipped(.temporaryFailure) }
        let task = Task { [analyzer] in
            await analyzer.analyze(photoId: asset.id, needLabels: needs.isSubjectOn, needText: needs.isTextOn,
                                   allowCloudDownloadForText: needs.isTextOn && allowNetwork, isBackground: isBackground)
        }
        activeAnalysis = task
        isBackgroundAnalysis = timeoutMs == nil
        let timeout = remaining.map { duration in
            Task {
                try await Task.sleep(for: duration)
                task.cancel()
            }
        }
        defer {
            timeout?.cancel()
            activeAnalysis = nil
            isBackgroundAnalysis = false
        }
        return await withTaskCancellationHandler { await task.value } onCancel: { task.cancel() }
    }

    func indexInBackground(isBackground: Bool, shouldContinue: @escaping @Sendable () -> Bool) async -> PhotoBackgroundRunOutcome {
        guard !backgroundActive else { return readSettings().isAnyOn && isPhotosEnabled() ? .workRemaining : .complete }
        backgroundActive = true
        defer { backgroundActive = false }
        do {
            return try await updateLibrary(isBackground: isBackground, shouldContinue: shouldContinue)
        } catch PhotoIndexStorageError.lockedBeforeFirstUnlock {
            PhotoSearchLog.record(.indexOpenLocked)
        } catch {
            PhotoSearchLog.record(.indexFailed, code: (error as NSError).code)
        }
        return readSettings().isAnyOn && isPhotosEnabled() ? .workRemaining : .complete
    }
}
