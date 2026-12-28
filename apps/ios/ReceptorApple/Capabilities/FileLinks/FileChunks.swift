import Foundation
import ReceptorCore

final class FileChunks: Sendable {
    static let chunkBytes = 256 * 1024

    private let url: URL
    private let handle: FileHandle
    private let version: FileVersion
    private let access: ScopedAccess?

    private init(url: URL, handle: FileHandle, version: FileVersion, access: ScopedAccess?) {
        self.url = url
        self.handle = handle
        self.version = version
        self.access = access
    }

    static func open(
        _ url: URL,
        contentType: String,
        access: ScopedAccess?,
        check: (FileHandle) throws -> Void
    ) throws -> OpenedFile {
        let handle = try FileHandle(forReadingFrom: url)
        try check(handle)
        let version = try LocalFile.readVersion(url)
        let chunks = FileChunks(url: url, handle: handle, version: version, access: access)
        return OpenedFile(
            contentType: contentType,
            version: version,
            chunks: AsyncThrowingStream(unfolding: { try chunks.readNext() })
        )
    }

    private func readNext() throws -> Data? {
        if let data = try handle.read(upToCount: Self.chunkBytes), !data.isEmpty {
            return data
        }
        guard try LocalFile.readVersion(url) == version else {
            throw GatewayReplyCutOff()
        }
        return nil
    }

    deinit {
        do {
            try handle.close()
        } catch {
            AppLog.record(.linkedFileCloseFailed)
        }
        access?.end()
    }
}
