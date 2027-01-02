import Foundation
import ReceptorCore
import Synchronization
import UIKit
@testable import Receptor

struct FakeCameraSource: CameraSource {
    var access = FakeAccess(.granted)
    var lenses: Set<CameraLens> = [.back, .front]

    func findAccess() -> IosAccess {
        access.find()
    }

    func askAccess() async -> IosAccess {
        access.ask()
    }

    func hasLens(_ lens: CameraLens) -> Bool {
        lenses.contains(lens)
    }
}

final class FakePhotoCamera: PhotoCamera {
    let frames = Mutex(true)
    let failsToStart = Mutex(false)
    let feed = CameraFeed()
    private let isOn = Mutex(false)
    private let photo: Data?

    init(photo: Data? = FakePhotoCamera.buildPhoto()) {
        self.photo = photo
    }

    func start(_ lens: CameraLens) async throws(CameraStop) {
        if failsToStart.withLock({ $0 }) { throw .unavailable }
        isOn.withLock { $0 = true }
    }

    func isRunning() async -> Bool {
        isOn.withLock { $0 }
    }

    func takePhoto() async throws(CameraStop) -> Data {
        guard let photo, await isRunning() else {
            throw .unavailable
        }
        return photo
    }

    func stop() async {
        isOn.withLock { $0 = false }
    }

    static func buildPhoto() -> Data {
        let output = NSMutableData()
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let image = UIGraphicsImageRenderer(size: CGSize(width: 40, height: 30), format: format).image { context in
            UIColor.systemTeal.setFill()
            context.fill(CGRect(x: 0, y: 0, width: 40, height: 30))
        }
        guard let source = image.cgImage,
              let destination = CGImageDestinationCreateWithData(output, "public.jpeg" as CFString, 1, nil) else {
            return Data()
        }
        let place = [kCGImagePropertyGPSLatitude: 37.8, kCGImagePropertyGPSLatitudeRef: "S"] as [CFString: Any]
        let maker = [kCGImagePropertyExifLensModel: "Back camera", kCGImagePropertyExifDateTimeOriginal: "2026:12:26 09:00:00"] as [CFString: Any]
        CGImageDestinationAddImage(destination, source, [
            kCGImagePropertyGPSDictionary: place, kCGImagePropertyExifDictionary: maker,
        ] as CFDictionary)
        CGImageDestinationFinalize(destination)
        return output as Data
    }
}

@MainActor
final class CameraFixture {
    let files = MemoryOutputFiles()
    let camera: FakePhotoCamera
    let preview: CameraPreview
    let state: Mutex<OwnerState>

    init(photo: Data? = FakePhotoCamera.buildPhoto(), isActive: Bool = true) {
        let camera = FakePhotoCamera(photo: photo)
        self.camera = camera
        preview = CameraPreview(
            camera: camera,
            activity: AppActivity(readState: { isActive ? .active : .background }),
            isPreviewing: { _ in camera.frames.withLock { $0 } },
            openWindow: { _ in {} }
        )
        state = Mutex(OwnerFixture.buildState(mode: .fullAccess))
    }

    func buildProvider(
        source: FakeCameraSource = FakeCameraSource(),
        readOwnerState: (@Sendable () -> OwnerState)? = nil
    ) -> CameraProvider {
        CameraProvider(
            source: source,
            stage: preview,
            readOwnerState: readOwnerState ?? { [self] in state.withLock { $0 } },
            ids: SystemIds.shared,
            environment: CapabilityFixture.buildEnvironment(files: files)
        )
    }
}
