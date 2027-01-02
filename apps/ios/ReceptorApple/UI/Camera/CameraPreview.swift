import AVFoundation
import Observation
import ReceptorCore
import UIKit

@MainActor
@Observable
final class CameraPreview {
    typealias CloseWindow = @MainActor () -> Void

    private(set) var shot: CameraShot?
    private(set) var secondsLeft: Int?
    private(set) var session = CameraSession()
    @ObservationIgnored private let isPreviewing: @MainActor ((any CameraViewfinder)?) -> Bool
    @ObservationIgnored weak var viewfinder: (any CameraViewfinder)?
    @ObservationIgnored let camera: any PhotoCamera
    @ObservationIgnored private let activity: AppActivity
    @ObservationIgnored private let openWindow: @MainActor (CameraPreview) -> CloseWindow?
    @ObservationIgnored private var closeWindow: CloseWindow?
    @ObservationIgnored private var stop: CameraStop?
    @ObservationIgnored private var observers: [NSObjectProtocol] = []
    @ObservationIgnored private var ticket: CameraSession.Ticket?
    @ObservationIgnored private var watcher: Task<Void, Never>?
    @ObservationIgnored private var stopping: Task<Void, Never>?
    @ObservationIgnored private var previousIdleSetting: Bool?
    @ObservationIgnored private var switching: CameraSession.Ticket?
    @ObservationIgnored private var grant = ""
    @ObservationIgnored var isCurrent: @MainActor (String, String) -> Bool = { _, _ in true }
    @ObservationIgnored var isAllowed: (String) -> Bool = { _ in true }

    init(
        camera: any PhotoCamera,
        activity: AppActivity = AppActivity(),
        isPreviewing: @escaping @MainActor ((any CameraViewfinder)?) -> Bool = { $0?.showsFrames == true },
        openWindow: @escaping @MainActor (CameraPreview) -> CloseWindow? = { CameraWindow.open($0) }
    ) {
        self.camera = camera
        self.isPreviewing = isPreviewing
        self.activity = activity
        self.openWindow = openWindow
    }

    func reserve(_ agent: String, grant: String = "") -> CameraSession.Ticket? {
        guard isCurrent(agent, grant) else { return nil }
        if session.connectionId == agent && self.grant != grant { cancel() }
        if session.isExpired(at: .now) { cancel() }
        guard ticket == nil, let next = session.reserve(for: agent, at: .now) else { return nil }
        self.grant = grant
        ticket = next
        stop = nil
        return next
    }

    func findPhoto(for caller: CommandCaller, path: String) -> CameraSession.Photo? {
        guard grant == caller.grant, isCurrent(caller.connectionId, grant), isAllowed(caller.connectionId), showsFrames else { return nil }
        return session.findPhoto(for: caller.connectionId, path: path, at: .now)
    }

    func allows(_ request: CameraSession.Ticket) -> Bool {
        session.allows(request, at: .now) && isCurrent(request.connectionId, grant) && isAllowed(request.connectionId) && showsFrames
    }

    func record(_ request: CameraSession.Ticket, path: String, photo: CameraSession.Photo) -> Bool {
        guard allows(request) else { return false }
        session.record(request, path: path, photo: photo, at: .now)
        guard !session.isPending(request) else { return false }
        secondsLeft = nil
        return true
    }

    func finish(_ request: CameraSession.Ticket) async {
        if ticket == request {
            if session.isPending(request) { cancel() }
            ticket = nil
        }
        await stopping?.value
    }

    func cancel(_ request: CameraSession.Ticket) {
        if ticket == request { cancel() }
    }

    func checkAccess() {
        if let id = session.connectionId, !isCurrent(id, grant) || !isAllowed(id) { cancel() }
    }

    func end(for id: String) {
        if session.connectionId == id { cancel() }
    }

    func open(_ shot: CameraShot, for request: CameraSession.Ticket) async throws(CameraStop) {
        guard ticket == request, isCurrent(request.connectionId, grant) && isAllowed(request.connectionId), session.start(request, at: .now) else {
            throw .cancelled
        }
        let previous = self.shot
        switching = request
        defer { if switching == request { switching = nil } }
        self.shot = shot
        await stopping?.value
        guard await activity.waitUntilActive() else { throw .leftApp }
        try requireOpen(shot)
        if previous == nil {
            watchLeaving()
            closeWindow = openWindow(self)
            guard closeWindow != nil else { throw .leftApp }
            previousIdleSetting = UIApplication.shared.isIdleTimerDisabled
            UIApplication.shared.isIdleTimerDisabled = true
        }
        if previous?.lens != shot.lens {
            if previous != nil { await camera.stop() }
            try requireOpen(shot)
            try await camera.start(shot.lens)
            try requireOpen(shot)
            viewfinder?.updateRotation()
        }
        try requireOpen(shot)
        let limit = ContinuousClock.now + .seconds(5)
        while !showsFrames {
            guard ContinuousClock.now < limit, await camera.isRunning() else { throw .unavailable }
            do { try await Task.sleep(for: .milliseconds(30)) } catch { throw .cancelled }
            try requireOpen(shot)
        }
        if previous == nil { watchSession() }
    }

    private var showsFrames: Bool {
        isPreviewing(viewfinder)
    }

    func show(secondsLeft: Int) {
        if stop == nil { self.secondsLeft = secondsLeft }
    }

    func findStop(at now: ContinuousClock.Instant = .now) async -> CameraStop? {
        if let stop { return stop }
        checkAccess()
        if session.isExpired(at: now) || !showsFrames { cancel() }
        guard await camera.isRunning() else { return stop ?? .unavailable }
        return stop
    }

    func takePhoto() async throws(CameraStop) -> Data {
        guard stop == nil, showsFrames else { throw .cancelled }
        do throws(CameraStop) {
            return try await camera.takePhoto()
        } catch {
            throw stop ?? error
        }
    }

    func cancel() {
        end(.cancelled)
    }

    private func requireOpen(_ shot: CameraShot) throws(CameraStop) {
        guard self.shot == shot, stop == nil, !Task.isCancelled else { throw stop ?? .cancelled }
    }

    private func end(_ reason: CameraStop) {
        guard shot != nil || session.connectionId != nil else { return }
        session.end()
        ticket = nil
        grant = ""
        switching = nil
        stop = reason
        watcher?.cancel()
        watcher = nil
        observers.forEach(NotificationCenter.default.removeObserver)
        observers.removeAll()
        secondsLeft = nil
        shot = nil
        closeWindow?()
        closeWindow = nil
        if let previousIdleSetting {
            UIApplication.shared.isIdleTimerDisabled = previousIdleSetting
            self.previousIdleSetting = nil
        }
        let previous = stopping
        stopping = Task { [camera] in
            await previous?.value
            await camera.stop()
        }
    }

    private func watchSession() {
        watcher = Task { [weak self] in
            while !Task.isCancelled {
                do { try await Task.sleep(for: .milliseconds(200)) } catch { return }
                guard let self else { return }
                if self.switching != nil { continue }
                if let reason = await self.findStop(), !Task.isCancelled, self.switching == nil {
                    self.end(reason)
                    return
                }
            }
        }
    }

    private func watchLeaving() {
        observe(UIApplication.willResignActiveNotification, reason: .leftApp)
        observe(UIApplication.didEnterBackgroundNotification, reason: .leftApp)
        observe(UIApplication.protectedDataWillBecomeUnavailableNotification, reason: .leftApp)
        observe(UIScene.willDeactivateNotification, reason: .leftApp)
        observe(AVCaptureSession.wasInterruptedNotification, object: camera.feed.session, reason: .unavailable)
        observe(AVCaptureSession.runtimeErrorNotification, object: camera.feed.session, reason: .unavailable)
    }

    private func observe(_ name: Notification.Name, object: AnyObject? = nil, reason: CameraStop) {
        observers.append(NotificationCenter.default.addObserver(forName: name, object: object, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { self?.end(reason) }
        })
    }
}
