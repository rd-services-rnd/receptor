import SwiftUI
import UIKit

@MainActor
final class CameraWindow {
    private let window: UIWindow

    private init(scene: UIWindowScene, content: some View) {
        window = UIWindow(windowScene: scene)
        window.windowLevel = .alert
        window.accessibilityViewIsModal = true
        window.rootViewController = UIHostingController(rootView: content)
    }

    static func open(_ preview: CameraPreview) -> CameraPreview.CloseWindow? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        guard let scene = scenes.first(where: { $0.activationState == .foregroundActive }) else {
            return nil
        }
        let opened = CameraWindow(scene: scene, content: LiveCameraPreview(preview: preview))
        opened.window.isHidden = false
        UIAccessibility.post(notification: .screenChanged, argument: opened.window)
        return { opened.close() }
    }

    private func close() {
        window.isHidden = true
        window.rootViewController = nil
        window.windowScene = nil
    }
}
