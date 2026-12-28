public struct PhotoIndexReconciliation: Sendable, Equatable {
    public let idsToDelete: Set<String>
    public let photosNeedingLabels: [PhotoLibraryAsset]
    public let photosNeedingText: [PhotoLibraryAsset]

    public init(
        idsToDelete: Set<String>,
        photosNeedingLabels: [PhotoLibraryAsset],
        photosNeedingText: [PhotoLibraryAsset]
    ) {
        self.idsToDelete = idsToDelete
        self.photosNeedingLabels = photosNeedingLabels
        self.photosNeedingText = photosNeedingText
    }
}

public struct PhotoNetworkState: Sendable, Equatable {
    public let isSatisfied: Bool
    public let isWifi: Bool
    public let isConstrained: Bool
    public let isExpensive: Bool

    public init(
        isSatisfied: Bool,
        isWifi: Bool,
        isConstrained: Bool,
        isExpensive: Bool
    ) {
        self.isSatisfied = isSatisfied
        self.isWifi = isWifi
        self.isConstrained = isConstrained
        self.isExpensive = isExpensive
    }
}

public enum PhotoBackgroundDownloadPolicy {
    public static func canDownloadFromCloud(isBackground: Bool, network: PhotoNetworkState) -> Bool {
        isBackground && network.isSatisfied && network.isWifi && !network.isConstrained && !network.isExpensive
    }
}

public enum PhotoImageQuality {
    public static let minExpectedLongSidePx = 256

    public static func isUsableForLabelling(
        imageWidth: Int, imageHeight: Int, assetWidth: Int, assetHeight: Int, isDegraded: Bool
    ) -> Bool {
        guard !isDegraded, imageWidth > 0, imageHeight > 0 else { return false }
        return max(assetWidth, assetHeight) < minExpectedLongSidePx || max(imageWidth, imageHeight) >= minExpectedLongSidePx
    }
}

public enum PhotoIndexPlan {
    public static func isBetween(takenAtMs: Int64?, sinceMs: Int64?, untilMs: Int64?) -> Bool {
        guard let takenAtMs else { return sinceMs == nil && untilMs == nil }
        return takenAtMs >= (sinceMs ?? .min) && takenAtMs <= (untilMs ?? .max)
    }

    public static func sortNewestFirst(_ assets: [PhotoLibraryAsset]) -> [PhotoLibraryAsset] {
        assets.sorted {
            let lhs = $0.takenAtMs ?? $0.modifiedMs ?? .min
            let rhs = $1.takenAtMs ?? $1.modifiedMs ?? .min
            return lhs == rhs ? $0.id < $1.id : lhs > rhs
        }
    }

    public static func filterAccessible(_ assets: [PhotoLibraryAsset], allowedIds: Set<String>) -> [PhotoLibraryAsset] {
        assets.filter { allowedIds.contains($0.id) }
    }

    public static func hasChanged(_ asset: PhotoLibraryAsset, row: IndexedPhoto) -> Bool {
        asset.modifiedMs != row.modifiedMs || asset.takenAtMs != row.takenAtMs
    }

    public static func needsLabels(_ asset: PhotoLibraryAsset, row: IndexedPhoto?, currentLabellerRevision: String) -> Bool {
        guard let row else { return true }
        return hasChanged(asset, row: row) || row.labellerRevision != currentLabellerRevision || (!row.isLabelsUnreadable && row.labels == nil)
    }

    public static func needsText(_ asset: PhotoLibraryAsset, row: IndexedPhoto?, currentTextRevision: String) -> Bool {
        guard let row else { return true }
        return hasChanged(asset, row: row) || row.textRevision != currentTextRevision || (!row.isTextUnreadable && row.recognizedText == nil)
    }

    public static func planReconciliation(
        currentAssets: [PhotoLibraryAsset], existingRows: [String: IndexedPhoto], settings: PhotoSearchSettings,
        currentLabellerRevision: String, currentTextRevision: String
    ) -> PhotoIndexReconciliation {
        let photos = sortNewestFirst(currentAssets.filter(\.isImage))
        return PhotoIndexReconciliation(
            idsToDelete: Set(existingRows.keys).subtracting(photos.map(\.id)),
            photosNeedingLabels: settings.isSubjectOn ? photos.filter {
                needsLabels($0, row: existingRows[$0.id], currentLabellerRevision: currentLabellerRevision)
            } : [],
            photosNeedingText: settings.isTextOn ? photos.filter {
                needsText($0, row: existingRows[$0.id], currentTextRevision: currentTextRevision)
            } : []
        )
    }

    public static func planChangeHistoryUpdate(
        changes: PhotoLibraryChanges, existingRows: [String: IndexedPhoto], fetchedAssets: [String: PhotoLibraryAsset],
        settings: PhotoSearchSettings, currentLabellerRevision: String, currentTextRevision: String
    ) -> PhotoIndexReconciliation {
        let affected = changes.insertedIds.union(changes.updatedIds).subtracting(changes.deletedIds)
        let plan = planReconciliation(
            currentAssets: affected.compactMap { fetchedAssets[$0] },
            existingRows: existingRows.filter { affected.contains($0.key) }, settings: settings,
            currentLabellerRevision: currentLabellerRevision, currentTextRevision: currentTextRevision
        )
        return PhotoIndexReconciliation(
            idsToDelete: plan.idsToDelete.union(changes.deletedIds.intersection(existingRows.keys)),
            photosNeedingLabels: plan.photosNeedingLabels, photosNeedingText: plan.photosNeedingText
        )
    }

    public static func evaluateSearch(
        accessible: [PhotoLibraryAsset], rows: [String: IndexedPhoto], subjectQueryWords: [String]?, textQueryTerms: [String]?,
        sinceMs: Int64?, untilMs: Int64?, limit: Int, currentLabellerRevision: String, currentTextRevision: String,
        minConfidence: Float = PhotoSubjects.defaultMinConfidence, inCloudIds: Set<String> = [],
        recordFailure: FailureRecorder = { _ in }
    ) -> PhotoSearchResult {
        let indexed = subjectQueryWords != nil || textQueryTerms != nil
        let photos = sortNewestFirst(accessible.filter {
            (!indexed || $0.isImage) && isBetween(takenAtMs: $0.takenAtMs, sinceMs: sinceMs, untilMs: untilMs)
        })
        var hits: [PhotoSearchHit] = []
        var searched = 0
        var unreadable = 0
        var inCloud = 0
        for photo in photos {
            let row = rows[photo.id]
            if subjectQueryWords != nil && needsLabels(photo, row: row, currentLabellerRevision: currentLabellerRevision)
                || textQueryTerms != nil && needsText(photo, row: row, currentTextRevision: currentTextRevision) {
                if inCloudIds.contains(photo.id) { inCloud += 1 }
                continue
            }
            if (subjectQueryWords != nil && row?.isLabelsUnreadable == true)
                || (textQueryTerms != nil && row?.isTextUnreadable == true) {
                unreadable += 1
                continue
            }
            searched += 1
            guard hits.count < limit else { continue }
            let labels = subjectQueryWords.map {
                PhotoSubjects.listMatchingLabels(row?.labels ?? [], queryWords: $0, minConfidence: minConfidence)
            } ?? []
            if subjectQueryWords != nil && labels.isEmpty { continue }
            let snippet = textQueryTerms.flatMap {
                PhotoTextSearch.findSnippet(rawText: row?.recognizedText ?? "", queryTerms: $0, recordFailure: recordFailure)
            }
            if textQueryTerms != nil && snippet == nil { continue }
            hits.append(PhotoSearchHit(photo: photo, matchedLabels: labels, snippet: snippet))
        }
        let coverage = PhotoSearchCoverage(
            searchedCount: searched, totalCount: photos.count, unreadablePhotoCount: unreadable, inCloudCount: inCloud
        )
        return PhotoSearchResult(hits: hits, coverage: coverage)
    }
}
