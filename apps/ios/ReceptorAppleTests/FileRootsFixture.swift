import Foundation
import Testing
@testable import Receptor

struct FileRootsFixture {
    let root: URL
    let roots: AppFileRoots

    init() throws {
        root = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        var urls: [AppFileRoot: URL] = [:]
        for name in AppFileRoot.allCases {
            let url = root.appending(path: name.name, directoryHint: .isDirectory)
            try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
            urls[name] = url
        }
        roots = AppFileRoots(urls: urls)
    }

    func write(_ text: String, at path: String) throws {
        try write(Data(text.utf8), at: path)
    }

    func write(_ data: Data, at path: String) throws {
        let url = root.appending(path: path)
        try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try data.write(to: url)
    }

    func delete() {
        do {
            try FileManager.default.removeItem(at: root)
        } catch {
            Issue.record(error)
        }
    }
}
