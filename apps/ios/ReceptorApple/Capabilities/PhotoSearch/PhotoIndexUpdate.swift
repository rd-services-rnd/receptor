import Foundation
import ReceptorCore

extension PhotoSearchIndex {
    func updateLibrary(isBackground: Bool, shouldContinue: @Sendable () -> Bool) async throws -> PhotoBackgroundRunOutcome {
        guard let settings = flushPendingDeletionAndReadSettings() else { return .workRemaining }
        guard settings.isAnyOn, canIndex() else { return .complete }
        guard try hasAccessOrClear() else { return .complete }
        guard foregroundActive == 0, !Task.isCancelled, shouldContinue() else { return .workRemaining }
        let version = generation
        let rows = try storage.listRows()
        let (plan, token) = try prepareUpdate(rows: rows, settings: settings)
        guard canIndex() else { return .complete }
        try storage.setFullScanComplete(false)
        try storage.deleteIds(plan.idsToDelete)
        let work = PhotoIndexPlan.sortNewestFirst(Array(Set(plan.photosNeedingLabels + plan.photosNeedingText)))
        var processed = 0
        var waitingOnCloudOrPreview = 0
        defer { PhotoSearchLog.recordCounts(.indexProgress, processed: processed, remaining: work.count - processed) }
        for asset in work {
            guard canIndex() else { return .complete }
            guard generation == version, foregroundActive == 0, !Task.isCancelled, shouldContinue(),
                  readSettings() == settings else { return readSettings().isAnyOn ? .workRemaining : .complete }
            guard try hasAccessOrClear() else { return .complete }
            let needs = workNeeded(asset, row: try storage.findRow(id: asset.id), settings: settings)
            guard needs.isAnyOn else {
                processed += 1
                continue
            }
            let allowNetwork = PhotoBackgroundDownloadPolicy.canDownloadFromCloud(
                isBackground: isBackground, network: networkCheck.readState()
            )
            let outcome = await analyze(asset, needs: needs, allowNetwork: allowNetwork, isBackground: isBackground)
            guard canIndex() else { return .complete }
            guard generation == version, !Task.isCancelled, shouldContinue(), readSettings() == settings else {
                return readSettings().isAnyOn ? .workRemaining : .complete
            }
            guard try hasAccessOrClear() else { return .complete }
            let row = try saveAnalysis(outcome, asset: asset, needs: needs)
            if !workNeeded(asset, row: row, settings: settings).isAnyOn {
                processed += 1
            } else if outcome.isWaitingOnCloudOrPreview {
                waitingOnCloudOrPreview += 1
            }
            if foregroundActive > 0 { return .workRemaining }
        }
        guard !Task.isCancelled, shouldContinue() else { return .workRemaining }
        if processed == work.count {
            try storage.saveChangeTokenData(token)
            try storage.setFullScanComplete(true)
            return .complete
        }
        return processed + waitingOnCloudOrPreview == work.count ? .waitingOnCloudOrPreview : .workRemaining
    }

    func saveAnalysis(_ outcome: PhotoAnalysisOutcome, asset: PhotoLibraryAsset, needs: PhotoSearchSettings) throws -> IndexedPhoto? {
        guard let current = library.listImageAssets(ids: [asset.id])[asset.id],
              current.modifiedMs == asset.modifiedMs, current.takenAtMs == asset.takenAtMs else {
            try storage.deleteIds([asset.id])
            return nil
        }
        let labels: [PhotoLabel]?
        let text: String?
        let labelsUnreadable: Bool
        let textUnreadable: Bool
        switch outcome {
        case .skipped: return nil
        case .unreadable:
            labels = nil
            text = nil
            labelsUnreadable = needs.isSubjectOn
            textUnreadable = needs.isTextOn
        case .analyzed(let foundLabels, let foundText, _, _, let failedLabels, let failedText):
            labels = foundLabels
            text = foundText
            labelsUnreadable = failedLabels
            textUnreadable = failedText
        }
        let updateLabels = labels != nil || labelsUnreadable
        let updateText = text != nil || textUnreadable
        guard updateLabels || updateText else { return nil }
        let previous: IndexedPhoto? = try storage.findRow(id: asset.id).flatMap {
            PhotoIndexPlan.hasChanged(asset, row: $0) ? nil : $0
        }
        let settings = readSettings()
        let row = IndexedPhoto(
            id: asset.id, modifiedMs: asset.modifiedMs, takenAtMs: asset.takenAtMs,
            labels: settings.isSubjectOn ? (updateLabels ? labels : previous?.labels) : nil,
            labellerRevision: settings.isSubjectOn ? (updateLabels ? analyzer.labellerRevision : previous?.labellerRevision ?? "") : "",
            recognizedText: settings.isTextOn ? (updateText ? text : previous?.recognizedText) : nil,
            textRevision: settings.isTextOn ? (updateText ? analyzer.textRevision : previous?.textRevision ?? "") : "",
            isLabelsUnreadable: settings.isSubjectOn && (updateLabels ? labelsUnreadable : previous?.isLabelsUnreadable == true),
            isTextUnreadable: settings.isTextOn && (updateText ? textUnreadable : previous?.isTextUnreadable == true)
        )
        try storage.saveRow(row)
        return row
    }

    private func hasAccessOrClear() throws -> Bool {
        switch library.findAccess() {
        case .granted, .limited: return true
        case .denied, .restricted:
            try clearAll()
            return false
        default: return false
        }
    }

    private func prepareUpdate(
        rows: [String: IndexedPhoto], settings: PhotoSearchSettings
    ) throws -> (PhotoIndexReconciliation, Data?) {
        if try storage.isFullScanComplete(), let token = try storage.findChangeTokenData() {
            switch library.fetchPersistentChanges(since: token) {
            case .changes(let changes, let latest):
                if library.findAccess() == .limited || rows.values.contains(where: { row in
                    (settings.isSubjectOn && row.labellerRevision != analyzer.labellerRevision)
                        || (settings.isTextOn && row.textRevision != analyzer.textRevision)
                }) {
                    return fullScan(rows: rows, settings: settings, token: latest)
                }
                let ids = Set(rows.keys)
                let revoked = ids.subtracting(library.listPermittedIds(among: ids))
                let affected = changes.insertedIds.union(changes.updatedIds)
                let update = PhotoLibraryChanges(
                    insertedIds: changes.insertedIds, updatedIds: changes.updatedIds, deletedIds: changes.deletedIds.union(revoked)
                )
                let plan = PhotoIndexPlan.planChangeHistoryUpdate(
                    changes: update, existingRows: rows, fetchedAssets: library.listImageAssets(ids: affected),
                    settings: settings, currentLabellerRevision: analyzer.labellerRevision, currentTextRevision: analyzer.textRevision
                )
                return (plan, latest)
            case .tokenExpired(let latest):
                return fullScan(rows: rows, settings: settings, token: latest ?? library.readCurrentChangeTokenData())
            case .unavailable: break
            }
        }
        return fullScan(rows: rows, settings: settings, token: library.readCurrentChangeTokenData())
    }

    private func fullScan(
        rows: [String: IndexedPhoto], settings: PhotoSearchSettings, token: Data?
    ) -> (PhotoIndexReconciliation, Data?) {
        let assets = library.listAllImageAssets()
        let permitted = library.listPermittedIds(among: Set(assets.map(\.id)))
        let plan = PhotoIndexPlan.planReconciliation(
            currentAssets: PhotoIndexPlan.filterAccessible(assets, allowedIds: permitted), existingRows: rows,
            settings: settings, currentLabellerRevision: analyzer.labellerRevision, currentTextRevision: analyzer.textRevision
        )
        return (plan, token)
    }
}
