import Foundation
import ReceptorProtocol
import Synchronization
import Testing
@testable import ReceptorCore

struct PhotoIndexPlanTests {
    private let both = PhotoSearchSettings(isSubjectOn: true, isTextOn: true)
    private let photo = PhotoLibraryAsset(id: "f", takenAtMs: 150, modifiedMs: 200)
    private let older = PhotoLibraryAsset(id: "p", takenAtMs: 100, kind: .live)

    private func row(_ id: String = "f", labels: String = "1", text: String = "2", failed: Bool = false) -> IndexedPhoto {
        IndexedPhoto(
            id: id, modifiedMs: id == "p" ? nil : 200, takenAtMs: id == "p" ? 100 : 150,
            labels: failed ? nil : [PhotoLabel(text: "Bird", confidence: 0.7)], labellerRevision: labels,
            recognizedText: failed ? nil : "Blue sky", textRevision: text, isUnreadable: failed
        )
    }

    @Test func unreadableTextOnlyAffectsSearchesThatNeedText() {
        let partial = IndexedPhoto(
            id: photo.id, modifiedMs: photo.modifiedMs, takenAtMs: photo.takenAtMs,
            labels: row().labels, labellerRevision: "1", textRevision: "2", isTextUnreadable: true
        )
        let labels = search([partial], text: nil, since: 150)
        #expect(labels.hits == [PhotoSearchHit(photo: photo, matchedLabels: ["Bird"])])
        #expect(labels.coverage.unreadablePhotoCount == 0)
        #expect(search([partial], subject: nil, since: 150).coverage.unreadablePhotoCount == 1)
        #expect(!PhotoIndexPlan.needsLabels(photo, row: partial, currentLabellerRevision: "1"))
        #expect(!PhotoIndexPlan.needsText(photo, row: partial, currentTextRevision: "2"))
        #expect(PhotoIndexPlan.needsText(photo, row: partial, currentTextRevision: "3"))
        let edited = PhotoLibraryAsset(id: photo.id, takenAtMs: 150, modifiedMs: 201)
        #expect(PhotoIndexPlan.needsText(edited, row: partial, currentTextRevision: "2"))
    }

    @Test func datesIncludeBoundsAndRequireKnownDatesWhenBounded() {
        #expect(PhotoIndexPlan.isBetween(takenAtMs: 10, sinceMs: 10, untilMs: 10))
        #expect(PhotoIndexPlan.isBetween(takenAtMs: nil, sinceMs: nil, untilMs: nil))
        #expect(!PhotoIndexPlan.isBetween(takenAtMs: nil, sinceMs: 0, untilMs: nil))
        #expect(!PhotoIndexPlan.isBetween(takenAtMs: nil, sinceMs: nil, untilMs: 8))
        #expect(!PhotoIndexPlan.isBetween(takenAtMs: 10, sinceMs: 11, untilMs: nil))
        #expect(!PhotoIndexPlan.isBetween(takenAtMs: 10, sinceMs: nil, untilMs: 9))
        #expect(!PhotoIndexPlan.isBetween(takenAtMs: 10, sinceMs: 11, untilMs: 9))
    }

    @Test func newestFirstFallsBackToModificationWithStableTies() {
        let assets = [PhotoLibraryAsset(id: "a"), older, photo, PhotoLibraryAsset(id: "b", modifiedMs: 150)]
        #expect(PhotoIndexPlan.sortNewestFirst(assets).map(\.id) == ["b", "f", "p", "a"])
        #expect(PhotoIndexPlan.filterAccessible(assets, allowedIds: ["p", "f"]) == [older, photo])
        #expect(PhotoIndexPlan.filterAccessible(assets, allowedIds: []).isEmpty)
    }

    @Test func emptyValuesAreIndexedAndFailuresWaitForNewInputOrRevision() {
        let empty = IndexedPhoto(id: "f", modifiedMs: 200, takenAtMs: 150, labels: [], labellerRevision: "1", recognizedText: "", textRevision: "2")
        let missing = IndexedPhoto(id: "f", modifiedMs: 200, takenAtMs: 150, labellerRevision: "1", textRevision: "2")
        for current in [empty, row(), row(failed: true)] {
            #expect(!PhotoIndexPlan.needsLabels(photo, row: current, currentLabellerRevision: "1"))
            #expect(!PhotoIndexPlan.needsText(photo, row: current, currentTextRevision: "2"))
            #expect(PhotoIndexPlan.needsLabels(photo, row: current, currentLabellerRevision: "2"))
            #expect(PhotoIndexPlan.needsText(photo, row: current, currentTextRevision: "3"))
            for changed in [PhotoLibraryAsset(id: "f", takenAtMs: 151, modifiedMs: 200), PhotoLibraryAsset(id: "f", takenAtMs: 150)] {
                #expect(PhotoIndexPlan.hasChanged(changed, row: current))
                #expect(PhotoIndexPlan.needsLabels(changed, row: current, currentLabellerRevision: "1"))
                #expect(PhotoIndexPlan.needsText(changed, row: current, currentTextRevision: "2"))
            }
        }
        for absent in [missing, nil] {
            #expect(PhotoIndexPlan.needsLabels(photo, row: absent, currentLabellerRevision: "1"))
            #expect(PhotoIndexPlan.needsText(photo, row: absent, currentTextRevision: "2"))
        }
    }

    @Test func reconciliationQueuesOnlyEnabledMissingOrStaleWork() {
        let new = PhotoLibraryAsset(id: "new", takenAtMs: 500)
        let edited = PhotoLibraryAsset(id: "edited", takenAtMs: 300)
        let rows = ["f": row(labels: "0"), "p": row("p", text: "1"), "edited": row("edited"), "gone": row("gone")]
        for settings in [both, PhotoSearchSettings(), .init(isSubjectOn: true), .init(isTextOn: true)] {
            let plan = PhotoIndexPlan.planReconciliation(
                currentAssets: [photo, older, edited, new], existingRows: rows, settings: settings,
                currentLabellerRevision: "1", currentTextRevision: "2"
            )
            #expect(plan.idsToDelete == ["gone"])
            #expect(plan.photosNeedingLabels == (settings.isSubjectOn ? [new, edited, photo] : []))
            #expect(plan.photosNeedingText == (settings.isTextOn ? [new, edited, older] : []))
        }
        let delta = PhotoIndexPlan.planChangeHistoryUpdate(
            changes: .init(insertedIds: ["new"], updatedIds: ["p", "edited"], deletedIds: ["gone"]),
            existingRows: rows, fetchedAssets: ["new": new, "edited": edited], settings: both,
            currentLabellerRevision: "1", currentTextRevision: "2"
        )
        #expect(delta.idsToDelete == ["p", "gone"])
        #expect(delta.photosNeedingLabels == [new, edited])
        #expect(delta.photosNeedingText == [new, edited])
    }

    private func search(
        _ rows: [IndexedPhoto], subject: String? = "bird", text: String? = "sky", since: Int64? = nil,
        until: Int64? = nil, limit: Int = 10, confidence: Float = 0.5
    ) -> PhotoSearchResult {
        PhotoIndexPlan.evaluateSearch(
            accessible: [older, photo, PhotoLibraryAsset(id: "video", kind: .video)],
            rows: Dictionary(uniqueKeysWithValues: rows.map { ($0.id, $0) }),
            subjectQueryWords: subject.map { [$0] }, textQueryTerms: text.map { [$0] },
            sinceMs: since, untilMs: until, limit: limit, currentLabellerRevision: "1", currentTextRevision: "2",
            minConfidence: confidence
        )
    }

    @Test func coverageCountsNonMatchesAndRowsAfterTheLimit() {
        let result = search([row(), row("p")], limit: 1)
        #expect(result.coverage == PhotoSearchCoverage(searchedCount: 2, totalCount: 2))
        #expect(result.coverage.formatNotes().isEmpty)
        #expect(result.hits == [PhotoSearchHit(photo: photo, matchedLabels: ["Bird"], snippet: "Blue sky")])
        #expect(search([row()], since: 150, until: 150).coverage == .init(searchedCount: 1, totalCount: 1))
        #expect(search([row()], since: 151).coverage.totalCount == 0)
        #expect(search([], since: 100).coverage == .init(searchedCount: 0, totalCount: 2))
        for miss in [search([row()], text: "cloud"), search([row()], subject: "cat"), search([row()], confidence: 0.8)] {
            #expect(miss.hits.isEmpty)
            #expect(miss.coverage.formatNotes() == ["Note: 1 of 2 photos searched so far. \(PhotoSearchCopy.lookThroughSheets)"])
        }
    }

    @Test func onlyRequestedIndexesAffectResults() {
        for stale in [row(labels: "0"), row(text: "1"), IndexedPhoto(id: "f")] {
            #expect(search([stale]).coverage.searchedCount == 0)
        }
        #expect(search([row(text: "1")], text: nil).hits == [PhotoSearchHit(photo: photo, matchedLabels: ["Bird"])])
        #expect(search([row(labels: "0")], subject: nil).hits == [PhotoSearchHit(photo: photo, snippet: "Blue sky")])
        let failed = row(failed: true)
        let dates = search([failed], subject: nil, text: nil)
        #expect(dates.hits.map(\.photo.id) == ["f", "p", "video"])
        #expect(dates.coverage.searchedCount == 3)
        let result = search([failed], since: 150)
        #expect(result.hits.isEmpty)
        #expect(result.coverage.isComplete)
        #expect(result.coverage.formatNotes() == ["Note: 1 photo couldn't be read."])
        let coverage = PhotoSearchCoverage(searchedCount: 1200, totalCount: 3000, unreadablePhotoCount: 3, inCloudCount: 1201)
        #expect(coverage.formatNotes() == [
            "Note: 1,200 of 3,000 photos searched so far. \(PhotoSearchCopy.lookThroughSheets)", "Note: 3 photos couldn't be read.",
            "Note: 1,201 photos are in iCloud and weren't searched yet."
        ])
    }

    @Test func downloadsRequireUnconstrainedBackgroundWifi() {
        for background in [true, false] {
            for wifi in [true, false] {
                for constrained in [true, false] {
                    for satisfied in [true, false] {
                        for expensive in [true, false] {
                            let state = PhotoNetworkState(
                                isSatisfied: satisfied, isWifi: wifi, isConstrained: constrained, isExpensive: expensive
                            )
                            #expect(PhotoBackgroundDownloadPolicy.canDownloadFromCloud(isBackground: background, network: state)
                                == (background && wifi && !constrained && !expensive && satisfied))
                        }
                    }
                }
            }
        }
    }

    @Test func smallOriginalsAreUsableButDegradedOrTinyPreviewsAreNot() {
        func usable(_ width: Int, _ height: Int, _ asset: Int, _ degraded: Bool = false) -> Bool {
            PhotoImageQuality.isUsableForLabelling(
                imageWidth: width, imageHeight: height, assetWidth: asset, assetHeight: asset, isDegraded: degraded
            )
        }
        #expect(usable(128, 128, 128))
        #expect(usable(128, 256, 1024))
        #expect(!usable(128, 255, 256))
        #expect(!usable(512, 512, 1024, true))
        #expect(!usable(0, 512, 1024))
        #expect(!usable(512, -1, 1024))
    }

    @Test func evaluateSearchForwardsFailureRecorderWithoutRecordingValidTerms() {
        let failures = Mutex<[String]>([])
        let result = PhotoIndexPlan.evaluateSearch(
            accessible: [photo], rows: [photo.id: row()], subjectQueryWords: nil, textQueryTerms: ["sky"],
            sinceMs: nil, untilMs: nil, limit: 10, currentLabellerRevision: "1", currentTextRevision: "2",
            recordFailure: { event in failures.withLock { $0.append(event) } }
        )
        #expect(result.hits.count == 1)
        #expect(failures.withLock { $0 }.isEmpty)
    }
}
