import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct PathBookmarks: FileBookmarks {
    var isStale = false

    func build(_ url: URL) -> Data? {
        Data(url.path(percentEncoded: false).utf8)
    }

    func resolve(_ bookmark: Data) -> ResolvedBookmark? {
        ResolvedBookmark(url: URL(filePath: String(decoding: bookmark, as: UTF8.self)), isStale: isStale)
    }
}

struct SharedFilesFixture {
    static let nowMs = CapabilityFixture.nowMs
    static let otherCaller = CommandCaller(connectionId: "c2", agentName: "ChatGPT", deadline: CallDeadline(arrivedAtMs: nowMs))

    let temporary: TemporaryFolder
    let shared: SharedFiles
    let roots: AppFileRoots
    let audit = AuditLog(store: InMemoryAuditStore(), clock: FixedClock(nowValueMs: nowMs))

    init(bookmarks: PathBookmarks = PathBookmarks()) throws {
        temporary = try TemporaryFolder()
        shared = SharedFiles(store: Self.buildStore(temporary.folder), bookmarks: bookmarks)
        roots = AppFileRoots(
            urls: [.files: temporary.root.appending(path: "files"), .out: temporary.root.appending(path: "out")],
            shared: shared
        )
    }

    var filesProvider: FilesProvider {
        FilesProvider(roots: roots, environment: environment)
    }

    var environment: CommandEnvironment {
        CapabilityFixture.buildEnvironment(files: roots)
    }

    static func buildStore(_ folder: StorageFolder) -> VersionedFileStore<SharedFilesState> {
        VersionedFileStore(folder: folder, name: .sharedFiles, unreadableName: .sharedFilesUnreadable)
    }

    func getUrl(_ path: String) -> URL {
        temporary.root.appending(path: path)
    }

    func write(_ text: String, at path: String) throws {
        try FileManager.default.createDirectory(at: getUrl(path).deletingLastPathComponent(), withIntermediateDirectories: true)
        try Data(text.utf8).write(to: getUrl(path))
    }

    func share(_ path: String, id: String = "i1", with connectionIds: [String] = ["c1"]) throws {
        let picked = try #require(shared.pick(getUrl(path)))
        let saved: Void? = shared.store.change { state in
            (state.sharing(picked, id: id, connectionIds: connectionIds), ())
        }
        #expect(saved != nil)
    }

    func delete() {
        temporary.delete()
    }
}
