import Foundation
import ReceptorCore

@MainActor
struct CameraTurn: CameraStage {
    let preview: CameraPreview
    let ticket: CameraSession.Ticket

    func open(_ shot: CameraShot) async throws(CameraStop) {
        try await preview.open(shot, for: ticket)
    }

    func show(secondsLeft: Int) {
        guard preview.allows(ticket) else { return }
        preview.show(secondsLeft: secondsLeft)
    }

    func findStop() async -> CameraStop? {
        guard preview.allows(ticket) else { return .cancelled }
        return await preview.findStop()
    }

    func takePhoto() async throws(CameraStop) -> Data {
        if let stop = await findStop() { throw stop }
        guard preview.allows(ticket) else { throw .cancelled }
        return try await preview.takePhoto()
    }

    func close(_ shot: CameraShot) {
        if preview.session.isPending(ticket) && !preview.allows(ticket) {
            preview.cancel()
        }
    }
}
