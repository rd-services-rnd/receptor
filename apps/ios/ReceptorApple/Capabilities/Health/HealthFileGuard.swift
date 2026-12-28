import Foundation
import ReceptorCore

extension HealthFiles {
    static let refusal = Reasons.fail(
        .never,
        "Apple Health files can't be copied or shared.",
        hint: "They stay on the phone. Give the values in your reply."
    )

    func requireNoHealth(at url: URL) throws {
        let parts = Self.resolveParts(url)
        let folders = try listHealthFolders()
        guard !isInHealthFolder(parts), !folders.contains(where: { Self.resolveParts($0).starts(with: parts) }) else {
            throw Self.refusal
        }
        if let identity = FileIdentity.find(url) {
            try requireNoHealth(identity, folders: folders)
        }
    }

    func requireNoHealth(in handle: FileHandle) throws {
        try requireNoHealth(try FileIdentity.get(handle), folders: try listHealthFolders())
    }

    private func requireNoHealth(_ identity: FileIdentity, folders: [URL]) throws {
        for folder in folders {
            let paths = try FileManager.default.subpathsOfDirectory(atPath: folder.path(percentEncoded: false))
            guard !paths.contains(where: { FileIdentity.find(folder.appending(path: $0)) == identity }) else {
                throw Self.refusal
            }
        }
    }

    private func isInHealthFolder(_ parts: [String]) -> Bool {
        let outParts = Self.resolveParts(outUrl)
        let agentAndFolder = parts.dropFirst(outParts.count).prefix(2)
        return parts.starts(with: outParts) && agentAndFolder.count == 2 && agentAndFolder.last?.lowercased() == Self.folderName
    }

    private func listHealthFolders() throws -> [URL] {
        guard LocalFile.isFolder(outUrl) else {
            return []
        }
        return try FileManager.default.contentsOfDirectory(at: outUrl, includingPropertiesForKeys: nil)
            .filter(LocalFile.isFolder)
            .flatMap { try FileManager.default.contentsOfDirectory(at: $0, includingPropertiesForKeys: nil) }
            .filter { $0.lastPathComponent.lowercased() == Self.folderName && LocalFile.isFolder($0) }
    }

    private static func resolveParts(_ url: URL) -> [String] {
        url.standardizedFileURL.resolvingSymlinksInPath().pathComponents.filter { $0 != "/" }
    }
}
