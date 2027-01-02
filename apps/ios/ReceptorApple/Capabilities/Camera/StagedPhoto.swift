import Foundation
import ReceptorCore

struct StagedPhoto: Sendable {
    enum Failure: Error { case restoreFailed }

    let path: String
    let temporary: URL?
    let replace: @MainActor @Sendable (() -> Bool) throws -> Bool

    static func write(_ bytes: Data, for location: AppFileLocation) throws -> Self {
        let temporary = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        try bytes.write(to: temporary, options: .atomic)
        return Self(path: location.agentPath, temporary: temporary) { accept in
            let target = location.url.path
            let source = temporary.path
            var directory: ObjCBool = false
            let exists = FileManager.default.fileExists(atPath: target, isDirectory: &directory)
            guard !directory.boolValue else { throw CocoaError(.fileWriteUnknown) }
            let flags = UInt32(exists ? RENAME_SWAP : RENAME_EXCL)
            guard renamex_np(source, target, flags) == 0 else { throw CocoaError(.fileWriteUnknown) }
            if accept() { return true }
            guard renamex_np(target, source, flags) == 0 else { throw Failure.restoreFailed }
            return false
        }
    }

    func discard() {
        guard let temporary else { return }
        if unlink(temporary.path) != 0 && errno != ENOENT { AppLog.record(.cameraTemporaryFileNotRemoved) }
    }
}

extension CameraPreview {
    func commit(
        _ staged: StagedPhoto, ticket: CameraSession.Ticket, photo: CameraSession.Photo,
        deadline: CallDeadline, clock: any ReceptorCore.Clock
    ) throws -> Bool {
        var canDiscard = true
        defer { if canDiscard { staged.discard() } }
        guard allows(ticket), !Task.isCancelled, !deadline.isOver(nowMs: clock.nowMs()) else { return false }
        do {
            return try staged.replace {
                guard !Task.isCancelled, !deadline.isOver(nowMs: clock.nowMs()) else { return false }
                return record(ticket, path: staged.path, photo: photo)
            }
        } catch StagedPhoto.Failure.restoreFailed {
            canDiscard = false
            throw StagedPhoto.Failure.restoreFailed
        }
    }
}
