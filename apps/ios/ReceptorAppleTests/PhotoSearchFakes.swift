import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

import Synchronization

final class FakePhotoSearchSettingsStore: PhotoSearchSettingsStoring {
    private let file: Mutex<PhotoSearchSettingsFile>
    let photosEnabled = Mutex(true)
    let failSave = Mutex(false)
    let failAcknowledgement = Mutex(false)

    init(_ value: PhotoSearchSettings = .init()) { file = Mutex(PhotoSearchSettingsFile(settings: value)) }
    func readFile() -> PhotoSearchSettingsFile { file.withLock { $0 } }
    func saveFile(_ file: PhotoSearchSettingsFile) -> Bool {
        if failSave.withLock({ $0 }) { return false }
        if file.pendingDeletion.isEmpty, failAcknowledgement.withLock({ $0 }) { return false }
        self.file.withLock { $0 = file }
        return true
    }
}

final class MemoryPhotoIndexStorage: PhotoIndexStoring {
    struct State {
        var rows: [String: IndexedPhoto] = [:]
        var token: Data?
        var complete = false
        var locked = false
        var failDelete = false
        var reads = 0

        func requireDeletion() throws {
            if locked { throw PhotoIndexStorageError.lockedBeforeFirstUnlock }
            if failDelete { throw PhotoIndexStorageError.unavailable(code: 1) }
        }
    }

    let state = Mutex(State())
    var snapshot: State { state.withLock { $0 } }

    func listRows() throws -> [String: IndexedPhoto] {
        try state.withLock {
            $0.reads += 1
            if $0.locked { throw PhotoIndexStorageError.lockedBeforeFirstUnlock }
            return $0.rows
        }
    }

    func findRow(id: String) -> IndexedPhoto? { state.withLock { $0.rows[id] } }
    func saveRow(_ row: IndexedPhoto) { state.withLock { $0.rows[row.id] = row } }

    func deleteIds(_ ids: Set<String>) {
        state.withLock { value in
            for id in ids { value.rows[id] = nil }
        }
    }

    func clearSwitchData(_ switchKind: PhotoSearchSwitch, otherSwitchOn: Bool) throws {
        guard otherSwitchOn else { return try clearAll() }
        try state.withLock { value in
            try value.requireDeletion()
            value.rows = value.rows.mapValues { row in
                IndexedPhoto(
                    id: row.id, modifiedMs: row.modifiedMs, takenAtMs: row.takenAtMs,
                    labels: switchKind == .subject ? nil : row.labels,
                    labellerRevision: switchKind == .subject ? "" : row.labellerRevision,
                    recognizedText: switchKind == .text ? nil : row.recognizedText,
                    textRevision: switchKind == .text ? "" : row.textRevision,
                    isLabelsUnreadable: switchKind != .subject && row.isLabelsUnreadable,
                    isTextUnreadable: switchKind != .text && row.isTextUnreadable
                )
            }.filter { _, row in
                row.isUnreadable || row.labels != nil || !row.labellerRevision.isEmpty || row.recognizedText != nil || !row.textRevision.isEmpty
            }
        }
    }

    func clearAll() throws {
        try state.withLock {
            try $0.requireDeletion()
            $0.rows.removeAll()
            $0.complete = false
            $0.token = nil
        }
    }
    func sizeBytes() -> Int64 { state.withLock { Int64($0.rows.count) } }
    func findChangeTokenData() -> Data? { state.withLock { $0.token } }
    func saveChangeTokenData(_ data: Data?) { state.withLock { $0.token = data } }
    func isFullScanComplete() -> Bool { state.withLock { $0.complete } }
    func setFullScanComplete(_ isComplete: Bool) { state.withLock { $0.complete = isComplete } }
}

final class FakePhotoSearchLibrary: PhotoSearchLibraryAccessing {
    struct State {
        var access = IosAccess.granted
        var assets: [PhotoLibraryAsset] = []
        var allowed: Set<String>?
        var batch = PhotoPersistentChangeBatch.changes(.init(), latestTokenData: Data([2]))
        var scans = 0
        var tokens: [Data] = []
        var listLimits: [Int?] = []
        var permittedChecks: [Set<String>] = []
        var lists: Int { listLimits.count }
        var thumbnails: [String: PhotoLoadedImage] = [:]
        var loadedIds: [String] = []
        var onLoadThumbnail: @Sendable (String) -> Void = { _ in }

        var visible: [PhotoLibraryAsset] {
            guard access == .granted || access == .limited else { return [] }
            return assets.filter { allowed?.contains($0.id) ?? true }
        }
    }

    let state = Mutex(State())
    var snapshot: State { state.withLock { $0 } }

    init(count: Int = 1) {
        state.withLock {
            $0.assets = (0..<count).map {
                PhotoLibraryAsset(id: "p\($0)", takenAtMs: Int64($0 + 1) * 1000, modifiedMs: 1, width: 40, height: 30)
            }
        }
    }

    func findAccess() -> IosAccess { state.withLock { $0.access } }
    func askAccess() async -> IosAccess { findAccess() }

    func listAssets(albumId: String?, sinceMs: Int64?, untilMs: Int64?, limit: Int?) -> [PhotoLibraryAsset]? {
        state.withLock { value in
            value.listLimits.append(limit)
            guard albumId == nil || albumId == "album" else { return nil }
            let assets = PhotoIndexPlan.sortNewestFirst(value.visible.filter {
                (albumId == nil || $0.id == "p0") && PhotoIndexPlan.isBetween(takenAtMs: $0.takenAtMs, sinceMs: sinceMs, untilMs: untilMs)
            })
            guard let limit else { return assets }
            return Array(assets.prefix(limit))
        }
    }

    func listAllImageAssets() -> [PhotoLibraryAsset] {
        state.withLock {
            $0.scans += 1
            return $0.visible.filter(\.isImage)
        }
    }

    func listImageAssets(ids: Set<String>) -> [String: PhotoLibraryAsset] {
        state.withLock { value in
            Dictionary(uniqueKeysWithValues: value.visible.filter { $0.isImage && ids.contains($0.id) }.map { ($0.id, $0) })
        }
    }

    func listPermittedIds(among ids: Set<String>) -> Set<String> {
        state.withLock {
            $0.permittedChecks.append(ids)
            return ids.intersection($0.visible.map(\.id))
        }
    }

    func readCurrentChangeTokenData() -> Data? { Data([1]) }

    func fetchPersistentChanges(since tokenData: Data) -> PhotoPersistentChangeBatch {
        state.withLock {
            $0.tokens.append(tokenData)
            return $0.batch
        }
    }

    func loadSheetThumbnail(id: String, maxPx: Int) async -> PhotoLoadedImage {
        let (thumbnail, onLoad) = state.withLock {
            $0.loadedIds.append(id)
            return ($0.thumbnails[id] ?? .inCloud, $0.onLoadThumbnail)
        }
        onLoad(id)
        return thumbnail
    }

    func loadLocalPreview(id: String, maxPx: Int) async -> PhotoLoadedImage { .inCloud }
    func loadFullImage(id: String, maxPx: Int, allowNetwork: Bool) async -> PhotoLoadedImage { .inCloud }
}

final class FakePhotoAssetAnalyzer: PhotoAssetAnalyzing {
    struct State {
        var revision = "1"
        var text = "sale today"
        var cloud = false
        var failed = false
        var textUnreadable = false
        var skip: PhotoSkipReason?
        var background: [Bool] = []
        var ids: [String] = []
        var downloads: [Bool] = []
        var onAnalyze: @Sendable () async -> Void = {}
    }

    let state = Mutex(State())
    var snapshot: State { state.withLock { $0 } }
    var labellerRevision: String { state.withLock { $0.revision } }
    var textRevision: String { state.withLock { $0.revision } }
    func listKnownSubjects() -> [String] { ["Dog", "Cat", "Dog"] }

    func analyze(
        photoId: String, needLabels: Bool, needText: Bool, allowCloudDownloadForText: Bool, isBackground: Bool
    ) async -> PhotoAnalysisOutcome {
        let value = state.withLock {
            $0.ids.append(photoId)
            $0.background.append(isBackground)
            $0.downloads.append(allowCloudDownloadForText)
            return $0
        }
        await value.onAnalyze()
        if let skip = value.skip { return .skipped(skip) }
        if value.failed { return .unreadable }
        let missing = needText && value.cloud && !allowCloudDownloadForText
        if missing && !needLabels { return .skipped(.inCloud) }
        return .analyzed(
            labels: needLabels ? [PhotoLabel(text: "Cat", confidence: 0.9)] : nil,
            recognizedText: needText && !missing && !value.textUnreadable ? value.text : nil,
            labelsSkipped: nil, textSkipped: missing ? .inCloud : nil, textUnreadable: needText && value.textUnreadable
        )
    }
}

final class FakePhotoNetworkCheck: PhotoNetworkChecking {
    let state = Mutex(PhotoNetworkState(isSatisfied: true, isWifi: true, isConstrained: false, isExpensive: false))
    func readState() -> PhotoNetworkState { state.withLock { $0 } }
}

final class AdvancingClock: ReceptorCore.Clock {
    private let time = Mutex<Int64>(0)
    let stepMs: Int64

    init(stepMs: Int64 = 0) { self.stepMs = stepMs }
    func nowMs() -> Int64 {
        time.withLock {
            let current = $0
            $0 += stepMs
            return current
        }
    }
}

struct PhotoSearchFixture: Sendable {
    let library: FakePhotoSearchLibrary
    let storage = MemoryPhotoIndexStorage()
    let analyzer = FakePhotoAssetAnalyzer()
    let network = FakePhotoNetworkCheck()
    let settingsStore: FakePhotoSearchSettingsStore
    let index: PhotoSearchIndex
    let provider: PhotoSearchProvider

    init(count: Int = 1, enabled: Bool = true, stepMs: Int64 = 0) {
        library = FakePhotoSearchLibrary(count: count)
        let settings = PhotoSearchSettings(isSubjectOn: enabled, isTextOn: enabled)
        settingsStore = FakePhotoSearchSettingsStore(settings)
        index = PhotoSearchIndex(
            settingsStore: settingsStore, storage: storage, library: library, analyzer: analyzer,
            networkCheck: network, clock: AdvancingClock(stepMs: stepMs),
            isPhotosEnabled: { [settingsStore] in settingsStore.photosEnabled.withLock { $0 } }
        )
        provider = PhotoSearchProvider(
            index: index, library: library, environment: CapabilityFixture.buildEnvironment(), ownerName: "Owner"
        )
    }

    func search(_ argv: String...) async throws -> CommandOutcome {
        let call = try IosCommandCall.parse(argv: ["photos", "search"] + argv)
        return await provider.runSearch(call, caller: CapabilityFixture.caller)
    }

    @discardableResult
    func update(background: Bool = true) async -> PhotoBackgroundRunOutcome {
        await index.indexInBackground(isBackground: background) { true }
    }
}

final class FakePhotoBiometric: BiometricAsking {
    private let outcome: BiometricOutcome
    private let requests = Mutex<[String]>([])
    var reasons: [String] { requests.withLock { $0 } }

    init(_ outcome: BiometricOutcome) { self.outcome = outcome }

    func findBiometry() -> Biometry? { .faceId }

    func ask(reason: String) async -> BiometricOutcome {
        requests.withLock { $0.append(reason) }
        return outcome
    }
}
