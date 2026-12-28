import Foundation
import ReceptorCore
import ReceptorProtocol
import UniformTypeIdentifiers

struct PreparedFile: Sendable {
    let file: ShareableFile
    let send: AskedSend
}

struct LinkedFiles: Sendable {
    static let photosFolder = "Photos"
    static let fallbackKind = "File"
    static let fallbackContentType = "application/octet-stream"

    let roots: AppFileRoots
    let originals: any PhotoOriginals

    func prepare(_ input: FilesShareInput, connectionId: String) async throws -> PreparedFile {
        switch input.source {
        case .photo(let id): try await preparePhoto(id: id, terms: input.terms)
        case .file(let path): try prepareFile(path, terms: input.terms, connectionId: connectionId)
        }
    }

    func open(_ link: FileLink) -> OpenedFile? {
        do {
            switch FilesShareSource.find(link.path) {
            case .photo(let id):
                guard let url = originals.findCopy(id: id, version: link.version) else {
                    return nil
                }
                return try openChecked(url, access: nil)
            case .file(let path):
                let location = try roots.scopedRoots(to: link.connectionId).getLocation(path)
                return try location.read { url in
                    try openChecked(url, access: location.access)
                }
            }
        } catch {
            AppLog.record(.linkedFileUnreadable)
            return nil
        }
    }

    private func openChecked(_ url: URL, access: ScopedAccess?) throws -> OpenedFile {
        try roots.healthFiles?.requireNoHealth(at: url)
        return try FileChunks.open(url, contentType: Self.buildContentType(url), access: access) { handle in
            try roots.healthFiles?.requireNoHealth(in: handle)
        }
    }

    private func preparePhoto(id: String, terms: FileLinkTerms) async throws -> PreparedFile {
        if let failure = await IosAccessCheck.requireRead(.photos, source: originals) {
            throw failure
        }
        let path = FilesShareSource.photosPrefix + id
        switch await originals.prepare(id: id) {
        case .ready(let url):
            let place = FilePlace(name: url.lastPathComponent, folder: Self.photosFolder)
            return try Self.build(url, path: path, place: place, terms: terms)
        case .downloading(let percent):
            throw FileReachText.buildDownloading(path, percent: percent)
        case .missing:
            throw Reasons.fail(.notFound, "No photo with id \(id).", hint: "Find ids with receptor photos search.")
        case .failed:
            throw Reasons.fail(.failed, "Photos couldn't give Receptor the original of \(id).")
        }
    }

    private func prepareFile(_ path: String, terms: FileLinkTerms, connectionId: String) throws -> PreparedFile {
        let scoped = try roots.scopedRoots(to: connectionId)
        let location = try scoped.getLocation(path)
        defer { location.endAccess() }
        try roots.healthFiles?.requireNoHealth(at: location.url)
        guard !location.isFolder else {
            throw Reasons.fail(.failed, "Receptor can't share \(location.agentPath), because it's a folder.", hint: "Share one file at a time.")
        }
        return try location.read { url in
            let place = try scoped.getPlace(url, of: location)
            return try Self.build(url, path: location.agentPath, place: place, terms: terms)
        }
    }

    private static func build(_ url: URL, path: String, place: FilePlace, terms: FileLinkTerms) throws -> PreparedFile {
        let version = try LocalFile.readVersion(url)
        return PreparedFile(
            file: ShareableFile(path: path, name: ShownText.clean(url.lastPathComponent), version: version),
            send: AskedSend(
                place: place,
                kind: UTType(filenameExtension: (place.name as NSString).pathExtension)?.localizedDescription ?? fallbackKind,
                sizeBytes: version.sizeBytes,
                needsReceptorOpen: SendEstimate.isTooBigForOneWake(sizeBytes: version.sizeBytes),
                link: terms
            )
        )
    }

    private static func buildContentType(_ url: URL) -> String {
        UTType(filenameExtension: url.pathExtension)?.preferredMIMEType ?? fallbackContentType
    }
}
