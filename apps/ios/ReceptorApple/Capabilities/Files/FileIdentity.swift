import Foundation

struct FileIdentity: Equatable, Sendable {
    struct Unreadable: Error {}

    let device: UInt64
    let number: UInt64

    private init(_ info: stat) {
        device = UInt64(truncatingIfNeeded: info.st_dev)
        number = UInt64(truncatingIfNeeded: info.st_ino)
    }

    static func find(_ url: URL) -> FileIdentity? {
        var info = stat()
        return stat(url.path(percentEncoded: false), &info) == 0 ? FileIdentity(info) : nil
    }

    static func get(_ handle: FileHandle) throws -> FileIdentity {
        var info = stat()
        guard fstat(handle.fileDescriptor, &info) == 0 else {
            throw Unreadable()
        }
        return FileIdentity(info)
    }
}
