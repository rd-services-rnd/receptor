import AVFoundation
import ReceptorCore
import Synchronization

struct CameraFeed: @unchecked Sendable {
    let session = AVCaptureSession()
}

protocol PhotoCamera: Sendable {
    var feed: CameraFeed { get }

    func start(_ lens: CameraLens) async throws(CameraStop)
    func isRunning() async -> Bool
    func takePhoto() async throws(CameraStop) -> Data
    func stop() async
}

actor SystemPhotoCamera: PhotoCamera {
    nonisolated let feed = CameraFeed()
    private let queue = DispatchSerialQueue(label: "app.receptor.camera")
    private let output = AVCapturePhotoOutput()
    private var rotation: AVCaptureDevice.RotationCoordinator?
    private var pending: PhotoCatch?

    private var session: AVCaptureSession {
        feed.session
    }

    nonisolated var unownedExecutor: UnownedSerialExecutor {
        queue.asUnownedSerialExecutor()
    }

    func start(_ lens: CameraLens) async throws(CameraStop) {
        guard let device = lens.findDevice(), let input = buildInput(device) else {
            throw .unavailable
        }
        session.beginConfiguration()
        session.sessionPreset = .photo
        session.inputs.forEach(session.removeInput)
        if session.canAddInput(input) {
            session.addInput(input)
        }
        if session.outputs.isEmpty, session.canAddOutput(output) {
            session.addOutput(output)
        }
        session.commitConfiguration()
        rotation = AVCaptureDevice.RotationCoordinator(device: device, previewLayer: nil)
        session.startRunning()
        guard isRunning() else {
            throw .unavailable
        }
    }

    func isRunning() -> Bool {
        session.isRunning && !session.isInterrupted
    }

    func takePhoto() async throws(CameraStop) -> Data {
        guard isRunning(), let connection = output.connection(with: .video) else {
            throw .unavailable
        }
        if let angle = rotation?.videoRotationAngleForHorizonLevelCapture, connection.isVideoRotationAngleSupported(angle) {
            connection.videoRotationAngle = angle
        }
        let photo = await withCheckedContinuation { continuation in
            let pending = PhotoCatch(continuation)
            self.pending = pending
            output.capturePhoto(with: AVCapturePhotoSettings(format: [AVVideoCodecKey: AVVideoCodecType.jpeg]), delegate: pending)
        }
        pending = nil
        guard let photo else {
            throw .unavailable
        }
        return photo
    }

    func stop() {
        pending?.finish(nil)
        session.stopRunning()
        session.beginConfiguration()
        session.inputs.forEach(session.removeInput)
        session.commitConfiguration()
        rotation = nil
    }

    private func buildInput(_ device: AVCaptureDevice) -> AVCaptureDeviceInput? {
        do {
            return try AVCaptureDeviceInput(device: device)
        } catch {
            AppLog.record(.cameraNotOpened)
            return nil
        }
    }
}

private final class PhotoCatch: NSObject, AVCapturePhotoCaptureDelegate, Sendable {
    private let continuation: Mutex<CheckedContinuation<Data?, Never>?>

    init(_ continuation: CheckedContinuation<Data?, Never>) {
        self.continuation = Mutex(continuation)
    }

    func finish(_ photo: Data?) {
        let waiting = continuation.withLock { waiting in
            defer { waiting = nil }
            return waiting
        }
        waiting?.resume(returning: photo)
    }

    func photoOutput(_ output: AVCapturePhotoOutput, didFinishProcessingPhoto photo: AVCapturePhoto, error: (any Error)?) {
        if error != nil {
            AppLog.record(.cameraCaptureFailed)
        }
        finish(error == nil ? photo.fileDataRepresentation() : nil)
    }

    func photoOutput(
        _ output: AVCapturePhotoOutput,
        didFinishCaptureFor resolvedSettings: AVCaptureResolvedPhotoSettings,
        error: (any Error)?
    ) {
        finish(nil)
    }
}
