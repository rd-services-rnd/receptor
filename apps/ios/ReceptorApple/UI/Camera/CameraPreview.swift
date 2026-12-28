import Foundation
import Observation
import ReceptorCore
import UIKit

@MainActor
@Observable
final class CameraPreview: CameraStage {
    typealias CloseWindow = @MainActor () -> Void

    private(set) var shot: CameraShot?
    private(set) var secondsLeft: Int?
    @ObservationIgnored let camera: any PhotoCamera
    @ObservationIgnored private let activity: AppActivity
    @ObservationIgnored private let openWindow: @MainActor (CameraPreview) -> CloseWindow?
    @ObservationIgnored private var closeWindow: CloseWindow?
    @ObservationIgnored private var stop: CameraStop?
    @ObservationIgnored private var leaving: (any NSObjectProtocol)?

    init(
        camera: any PhotoCamera,
        activity: AppActivity = AppActivity(),
        openWindow: @escaping @MainActor (CameraPreview) -> CloseWindow? = { CameraWindow.open($0) }
    ) {
        self.camera = camera
        self.activity = activity
        self.openWindow = openWindow
    }

    func open(_ shot: CameraShot) async throws(CameraStop) {
        guard self.shot == nil else {
            throw .inUse
        }
        self.shot = shot
        stop = nil
        guard await activity.waitUntilActive() else {
            throw .leftApp
        }
        try requireOpen(shot)
        watchLeaving()
        closeWindow = openWindow(self)
        guard closeWindow != nil else {
            throw .leftApp
        }
        try await camera.start(shot.lens)
        guard self.shot == shot, stop == nil else {
            await camera.stop()
            throw stop ?? .cancelled
        }
    }

    func show(secondsLeft: Int) {
        if stop == nil {
            self.secondsLeft = secondsLeft
        }
    }

    func findStop() async -> CameraStop? {
        if let stop {
            return stop
        }
        return await camera.isRunning() ? nil : .unavailable
    }

    func takePhoto() async throws(CameraStop) -> Data {
        do throws(CameraStop) {
            return try await camera.takePhoto()
        } catch {
            throw stop ?? error
        }
    }

    func close(_ shot: CameraShot) async {
        guard self.shot == shot else {
            return
        }
        hide()
        await camera.stop()
        self.shot = nil
    }

    func cancel() {
        end(.cancelled)
    }

    private func requireOpen(_ shot: CameraShot) throws(CameraStop) {
        guard self.shot == shot else {
            throw .cancelled
        }
    }

    private func end(_ reason: CameraStop) {
        guard shot != nil, stop == nil else {
            return
        }
        stop = reason
        hide()
        Task { await camera.stop() }
    }

    private func hide() {
        closeWindow?()
        closeWindow = nil
        secondsLeft = nil
        if let leaving {
            NotificationCenter.default.removeObserver(leaving)
        }
        leaving = nil
    }

    private func watchLeaving() {
        leaving = NotificationCenter.default.addObserver(
            forName: UIApplication.willResignActiveNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            MainActor.assumeIsolated { self?.end(.leftApp) }
        }
    }
}
