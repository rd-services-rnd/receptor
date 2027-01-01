import AVFoundation
import SwiftUI
import UIKit

struct Viewfinder: UIViewRepresentable {
    let session: AVCaptureSession
    let owner: CameraPreview

    func makeUIView(context: Context) -> ViewfinderView {
        let view = ViewfinderView(session: session)
        owner.viewfinder = view
        return view
    }

    func updateUIView(_ view: ViewfinderView, context: Context) {}
}

final class ViewfinderView: UIView {
    var showsFrames: Bool {
        window?.isHidden == false && !isHidden && !bounds.isEmpty && preview.isPreviewing
    }

    private let preview: AVCaptureVideoPreviewLayer
    private var rotation: AVCaptureDevice.RotationCoordinator?

    init(session: AVCaptureSession) {
        preview = AVCaptureVideoPreviewLayer(session: session)
        preview.videoGravity = .resizeAspect
        super.init(frame: .zero)
        layer.addSublayer(preview)
        let input = session.inputs.lazy.compactMap { $0 as? AVCaptureDeviceInput }.first
        rotation = input.map { AVCaptureDevice.RotationCoordinator(device: $0.device, previewLayer: preview) }
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        nil
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        preview.frame = bounds
        guard let angle = rotation?.videoRotationAngleForHorizonLevelPreview,
              let connection = preview.connection, connection.isVideoRotationAngleSupported(angle) else {
            return
        }
        connection.videoRotationAngle = angle
    }
}
