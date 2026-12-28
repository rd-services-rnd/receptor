import AVFoundation
import ReceptorCore

protocol CameraSource: IosAccessSource {
    func hasLens(_ lens: CameraLens) -> Bool
}

struct SystemCameraSource: CameraSource {
    func findAccess() -> IosAccess {
        guard CameraLens.allCases.contains(where: hasLens) else {
            return .notOnDevice
        }
        return switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .notDetermined: .notAsked
        case .restricted: .restricted
        case .denied: .denied
        case .authorized: .granted
        @unknown default: .denied
        }
    }

    func askAccess() async -> IosAccess {
        guard findAccess() == .notAsked else {
            return findAccess()
        }
        return await AVCaptureDevice.requestAccess(for: .video) ? .granted : findAccess()
    }

    func hasLens(_ lens: CameraLens) -> Bool {
        lens.findDevice() != nil
    }
}

extension CameraLens {
    func findDevice() -> AVCaptureDevice? {
        AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: self == .back ? .back : .front)
    }
}
