import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

import SQLite3

struct PhotoIndexDatabaseTests {
    private let row = IndexedPhoto(
        id: "asset", modifiedMs: 100, takenAtMs: 80, labels: [PhotoLabel(text: "water_body", confidence: 0.65)],
        labellerRevision: "1", recognizedText: "Blue\nsky", textRevision: "2"
    )

    private func withDirectory(_ body: (URL) throws -> Void) throws {
        let root = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        defer {
            do { try FileManager.default.removeItem(at: root) }
            catch { Issue.record("Could not remove temporary photo index") }
        }
        try body(root.appending(path: "photo-search", directoryHint: .isDirectory))
    }

    private func writeSQL(_ sql: String, directory: URL) throws {
        var handle: OpaquePointer?
        let code = sqlite3_open(directory.appending(path: "index.db").path(percentEncoded: false), &handle)
        defer { sqlite3_close(handle) }
        try #require(code == SQLITE_OK)
        try #require(sqlite3_exec(handle, sql, nil, nil, nil) == SQLITE_OK)
    }

    @Test func unreadableFlagsPersistIndependentlyAndClearWithTheirSwitch() throws {
        try withDirectory { directory in
            let labels = IndexedPhoto(id: "labels", labels: row.labels, labellerRevision: "1", textRevision: "2", isTextUnreadable: true)
            let text = IndexedPhoto(id: "text", labellerRevision: "1", recognizedText: "café", textRevision: "2", isLabelsUnreadable: true)
            let token = Data([255, 0, 128])
            do {
                let db = PhotoIndexDatabase(directory: directory)
                try db.saveRow(labels)
                try db.saveRow(text)
                try db.saveChangeTokenData(token)
            }
            let reopened = PhotoIndexDatabase(directory: directory)
            #expect(try reopened.listRows() == ["labels": labels, "text": text])
            #expect(try reopened.findChangeTokenData() == token)
            try reopened.clearSwitchData(.text, otherSwitchOn: true)
            #expect(try reopened.findRow(id: "labels") == IndexedPhoto(id: "labels", labels: row.labels, labellerRevision: "1"))
            #expect(try reopened.findRow(id: "text") == IndexedPhoto(id: "text", labellerRevision: "1", isLabelsUnreadable: true))
        }
    }

    @Test func corruptSettingsPersistDeletionUntilTheIndexIsRemoved() async throws {
        let temporary = try TemporaryFolder()
        defer { temporary.delete() }
        let folder = temporary.folder
        let db = PhotoIndexDatabase(folder: folder)
        try db.saveRow(row)
        let invalid = Data("invalid".utf8)
        try Data("older".utf8).write(to: folder.fileUrl(.photoSearchSettingsUnreadable))
        try invalid.write(to: folder.fileUrl(.photoSearchSettings))
        let recovered = FilePhotoSearchSettingsStore(folder: folder).readFile()
        #expect(recovered.settings == PhotoSearchSettings())
        #expect(recovered.pendingDeletion.clearAll)
        #expect(try Data(contentsOf: folder.fileUrl(.photoSearchSettingsUnreadable)) == invalid)
        let reopened = FilePhotoSearchSettingsStore(folder: folder)
        #expect(reopened.readFile() == recovered)
        #expect(db.sizeBytes() > 0)
        let index = PhotoSearchIndex(
            settingsStore: reopened, storage: db, library: FakePhotoSearchLibrary(), analyzer: FakePhotoAssetAnalyzer(),
            networkCheck: FakePhotoNetworkCheck(), clock: AdvancingClock()
        )
        #expect(await index.retryPendingDeletion())
        #expect(db.sizeBytes() == 0)
        #expect(FilePhotoSearchSettingsStore(folder: folder).readFile().pendingDeletion == .none)
    }

    @Test func rowsAndMetadataPersistAcrossConnections() throws {
        try withDirectory { directory in
            let failed = IndexedPhoto(id: "failed", isUnreadable: true)
            let token = Data([0, 255, 1])
            do {
                let db = PhotoIndexDatabase(directory: directory)
                #expect(try db.findRow(id: row.id) == nil)
                #expect(try !db.isFullScanComplete())
                try db.saveRow(row)
                try db.saveRow(failed)
                try db.saveChangeTokenData(token)
                try db.setFullScanComplete(true)
            }
            let db = PhotoIndexDatabase(directory: directory)
            #expect(try db.listRows() == [row.id: row, failed.id: failed])
            #expect(try db.findRow(id: row.id) == row)
            #expect(try db.findChangeTokenData() == token)
            #expect(try db.isFullScanComplete())
            try db.saveChangeTokenData(nil)
            try db.setFullScanComplete(false)
            #expect(try db.findChangeTokenData() == nil)
            #expect(try !db.isFullScanComplete())
            try db.saveRow(IndexedPhoto(id: row.id, labels: [], recognizedText: ""))
            #expect(try db.findRow(id: row.id)?.labels == [])
            #expect(try db.findRow(id: row.id)?.recognizedText == "")
            try db.deleteIds([failed.id, "absent"])
            #expect(try db.listRows().count == 1)
        }
    }

    @Test func corruptUnknownAndInvalidLabelDataRebuildOnce() throws {
        for sql in ["", "PRAGMA user_version = 99", "UPDATE photos SET labels_json = 'bad'"] {
            try withDirectory { directory in
                try PhotoIndexDatabase(directory: directory).saveRow(row)
                if sql.isEmpty {
                    try Data("garbage bytes".utf8).write(to: directory.appending(path: "index.db"))
                } else {
                    try writeSQL(sql, directory: directory)
                }
                let db = PhotoIndexDatabase(directory: directory)
                #expect(try db.listRows().isEmpty)
                try db.saveRow(row)
                #expect(try db.findRow(id: row.id) == row)
            }
        }
    }

    @Test func lockedIndexKeepsItsContents() throws {
        try withDirectory { directory in
            try PhotoIndexDatabase(directory: directory).saveRow(row)
            let locked = PhotoIndexDatabase(directory: directory, isProtectedDataAvailable: { false })
            #expect(throws: PhotoIndexStorageError.lockedBeforeFirstUnlock) { try locked.listRows() }
            #expect(throws: PhotoIndexStorageError.lockedBeforeFirstUnlock) { try locked.clearAll() }
            #expect(try PhotoIndexDatabase(directory: directory).findRow(id: row.id) == row)
        }
    }

    @Test func directoryAndDatabaseAreProtectedAndExcludedFromBackup() throws {
        try withDirectory { directory in
            let db = PhotoIndexDatabase(directory: directory)
            func verifyProtection() throws {
                for var url in [directory, directory.appending(path: "index.db")] {
                    url.removeAllCachedResourceValues()
                    #if !targetEnvironment(simulator)
                    let attributes = try FileManager.default.attributesOfItem(atPath: url.path(percentEncoded: false))
                    #expect(attributes[.protectionKey] as? FileProtectionType == .completeUntilFirstUserAuthentication)
                    #endif
                    #expect(try url.resourceValues(forKeys: [.isExcludedFromBackupKey]).isExcludedFromBackup == true)
                }
            }
            try db.saveRow(row)
            try verifyProtection()
            #expect(db.sizeBytes() > 0)
            try db.clearAll()
            #expect(db.sizeBytes() == 0)
            #expect(!FileManager.default.fileExists(atPath: directory.path(percentEncoded: false)))
            #expect(try db.listRows().isEmpty)
            try verifyProtection()
        }
    }

    @Test func disablingOnlyOneSwitchPreservesTheOther() throws {
        for kind in PhotoSearchSwitch.allCases {
            try withDirectory { directory in
                let db = PhotoIndexDatabase(directory: directory)
                try db.saveRow(row)
                let orphan = kind == .subject
                    ? IndexedPhoto(id: "orphan", labels: row.labels, labellerRevision: "1")
                    : IndexedPhoto(id: "orphan", recognizedText: row.recognizedText, textRevision: "2")
                try db.saveRow(orphan)
                let url = directory.appending(path: "index.db")
                let removed = Data((kind == .subject ? "water_body" : "Blue\nsky").utf8)
                let kept = Data((kind == .subject ? "Blue\nsky" : "water_body").utf8)
                #expect(try Data(contentsOf: url).range(of: removed) != nil)
                try db.clearSwitchData(kind, otherSwitchOn: true)
                #expect(try db.findRow(id: orphan.id) == nil)
                let bytes = try Data(contentsOf: url)
                #expect(bytes.range(of: removed) == nil)
                #expect(bytes.range(of: kept) != nil)
                let saved = try #require(try db.findRow(id: row.id))
                #expect(saved.labels == (kind == .subject ? nil : row.labels))
                #expect(saved.labellerRevision == (kind == .subject ? "" : row.labellerRevision))
                #expect(saved.recognizedText == (kind == .text ? nil : row.recognizedText))
                #expect(saved.textRevision == (kind == .text ? "" : row.textRevision))
                try db.clearSwitchData(kind == .subject ? .text : .subject, otherSwitchOn: false)
                #expect(db.sizeBytes() == 0)
                #expect(!FileManager.default.fileExists(atPath: directory.path(percentEncoded: false)))
            }
        }
    }

    @Test func settingsPreserveNewerVersionsAndMoveInvalidDataAside() throws {
        try withDirectory { directory in
            let folder = StorageFolder(url: directory.deletingLastPathComponent())
            let url = folder.url.appending(path: "photo-search-settings.json")
            let store = FilePhotoSearchSettingsStore(folder: folder)
            let enabled = PhotoSearchSettings(isSubjectOn: true)
            #expect(store.read() == PhotoSearchSettings())
            #expect(store.save(enabled))
            #expect(FilePhotoSearchSettingsStore(folder: folder).read() == enabled)
            let pending = PhotoPendingDeletion.none.adding(.text)
            #expect(store.saveFile(PhotoSearchSettingsFile(settings: enabled, pendingDeletion: pending)))
            #expect(store.save(PhotoSearchSettings()))
            let reopened = FilePhotoSearchSettingsStore(folder: folder)
            #expect(reopened.readFile() == PhotoSearchSettingsFile(settings: .init(), pendingDeletion: pending))
            let newer = Data(#"{"version":99}"#.utf8)
            try newer.write(to: url)
            #expect(!store.save(enabled))
            #expect(try Data(contentsOf: url) == newer)
            let invalid = Data("invalid".utf8)
            try invalid.write(to: url)
            #expect(store.read() == PhotoSearchSettings())
            #expect(store.readFile().pendingDeletion.clearAll)
            #expect(try Data(contentsOf: folder.url.appending(path: "photo-search-settings.unreadable.json")) == invalid)
            #expect(store.save(enabled))
        }
    }

    @Test func deletedAndReplacedRowsLeaveNoRawTextBytes() throws {
        try withDirectory { directory in
            let db = PhotoIndexDatabase(directory: directory)
            let url = directory.appending(path: "index.db")
            let padding = String(repeating: "overflow_page_padding_", count: 250)
            let removedText = padding + "distinctive_deleted_receipt_token_7711"
            let replacedText = padding + "distinctive_replaced_receipt_token_8822"
            try db.saveRow(IndexedPhoto(id: "p1", recognizedText: removedText, textRevision: "1"))
            #expect(try Data(contentsOf: url).range(of: Data("distinctive_deleted_receipt_token_7711".utf8)) != nil)
            try db.deleteIds(["p1"])
            #expect(try Data(contentsOf: url).range(of: Data("distinctive_deleted_receipt_token_7711".utf8)) == nil)
            try db.saveRow(IndexedPhoto(id: "p2", recognizedText: replacedText, textRevision: "1"))
            #expect(try Data(contentsOf: url).range(of: Data("distinctive_replaced_receipt_token_8822".utf8)) != nil)
            try db.saveRow(IndexedPhoto(id: "p2", recognizedText: "short", textRevision: "2"))
            #expect(try Data(contentsOf: url).range(of: Data("distinctive_replaced_receipt_token_8822".utf8)) == nil)
            #expect(try db.findRow(id: "p2")?.recognizedText == "short")
        }
    }
}
