import BackgroundTasks
import Foundation
import ReceptorCore
import Synchronization
import UIKit

protocol PhotoBackgroundScheduling: Sendable {
    func cancel(identifier: String)
    func submit(identifier: String, earliestBeginDate: Date)
}

struct SystemPhotoBackgroundScheduler: PhotoBackgroundScheduling {
    func cancel(identifier: String) {
        BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: identifier)
    }

    func submit(identifier: String, earliestBeginDate: Date) {
        let scheduler = BGTaskScheduler.shared
        let request = BGProcessingTaskRequest(identifier: identifier)
        request.requiresExternalPower = true
        request.requiresNetworkConnectivity = false
        request.earliestBeginDate = earliestBeginDate
        if #available(iOS 27.0, *) {
            let answered = Mutex(false)
            scheduler.submitTaskRequest(request) { error in
                guard answered.withLock({ answered in
                    guard !answered else { return false }
                    answered = true
                    return true
                }) else { return }
                if let error { PhotoSearchLog.record(.scheduleFailed, code: (error as NSError).code) }
            }
        } else {
            do {
                try scheduler.submit(request)
            } catch {
                PhotoSearchLog.record(.scheduleFailed, code: (error as NSError).code)
            }
        }
    }
}

final class PhotoSearchBackgroundWork: Sendable {
    static let processingTaskIdentifier = "app.receptor.ios.photo-search-index"
    private let scheduler: any PhotoBackgroundScheduling
    private let index: PhotoSearchIndex
    private let isAppActive: @Sendable () async -> Bool
    private let foreground = Mutex<Task<Void, Never>?>(nil)

    init(
        index: PhotoSearchIndex,
        scheduler: any PhotoBackgroundScheduling = SystemPhotoBackgroundScheduler(),
        isAppActive: @escaping @Sendable () async -> Bool = {
            await MainActor.run { UIApplication.shared.applicationState == .active }
        }
    ) {
        self.scheduler = scheduler
        self.index = index
        self.isAppActive = isAppActive
    }

    static func register(findWork: @escaping @Sendable () async -> PhotoSearchBackgroundWork?) {
        let registered = BGTaskScheduler.shared.register(forTaskWithIdentifier: Self.processingTaskIdentifier, using: nil) { task in
            guard let processing = task as? BGProcessingTask else {
                task.setTaskCompleted(success: false)
                return
            }
            let run = ProcessingRun(processing)
            processing.expirationHandler = { run.expire() }
            run.start {
                guard let work = await findWork() else {
                    run.complete(success: false)
                    return
                }
                await work.handleBackgroundRun { Task.isCancelled || run.isComplete }
                run.complete(success: !Task.isCancelled)
            }
        }
        if !registered { PhotoSearchLog.record(.registrationFailed) }
    }

    @MainActor
    func watchForeground(_ centre: NotificationCenter = .default) {
        _ = centre.addObserver(forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main) { [weak self] _ in
            guard let self else { return }
            self.startForegroundWork()
            Task(priority: .utility) { [index = self.index] in _ = await index.retryPendingDeletion() }
        }
        _ = centre.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { [weak self] _ in
            self?.stopForegroundWork()
        }
    }

    func syncCurrentSchedule() async {
        let file = await index.readSettingsFile()
        let isOn = await index.canIndex() && file.settings.isAnyOn
        syncSchedule(isAnyOn: isOn, hasPendingDeletion: !file.pendingDeletion.isEmpty)
    }

    func handleBackgroundRun(isCancelled: @escaping @Sendable () -> Bool) async {
        let before = await index.readSettingsFile()
        let pending = !before.pendingDeletion.isEmpty
        let photosOn = await index.canIndex()
        let shouldIndex = before.settings.isAnyOn && photosOn
        syncSchedule(isAnyOn: shouldIndex, hasPendingDeletion: pending)
        guard shouldIndex || pending else { return }
        let outcome = await index.indexInBackground(isBackground: true) { !isCancelled() }
        let after = await index.readSettingsFile()
        let afterOn = await index.canIndex() && after.settings.isAnyOn
        syncSchedule(isAnyOn: afterOn, outcome: outcome, hasPendingDeletion: !after.pendingDeletion.isEmpty)
    }

    func syncSchedule(
        isAnyOn: Bool, outcome: PhotoBackgroundRunOutcome = .workRemaining, hasPendingDeletion: Bool = false
    ) {
        Self.syncSchedule(isAnyOn: isAnyOn, scheduler: scheduler, outcome: outcome, hasPendingDeletion: hasPendingDeletion)
    }

    static func syncSchedule(
        isAnyOn: Bool, scheduler: any PhotoBackgroundScheduling,
        outcome: PhotoBackgroundRunOutcome = .workRemaining, hasPendingDeletion: Bool = false
    ) {
        guard let seconds = PhotoBackgroundSchedule.findDelaySeconds(
            isAnySwitchOn: isAnyOn, outcome: outcome, hasPendingDeletion: hasPendingDeletion
        ) else {
            scheduler.cancel(identifier: Self.processingTaskIdentifier)
            return
        }
        scheduler.submit(identifier: Self.processingTaskIdentifier, earliestBeginDate: Date(timeIntervalSinceNow: TimeInterval(seconds)))
    }

    func startForegroundWork() {
        foreground.withLock { task in
            let previous = task
            previous?.cancel()
            task = Task(priority: .utility) { [index, isAppActive] in
                await previous?.value
                guard !Task.isCancelled, await isAppActive() else { return }
                _ = await index.indexInBackground(isBackground: false) { !Task.isCancelled }
            }
        }
    }

    func stopForegroundWork() {
        foreground.withLock {
            $0?.cancel()
            $0 = nil
        }
    }
}

final class ProcessingRun: @unchecked Sendable {
    private struct State {
        var task: Task<Void, Never>?
        var isComplete = false
    }

    private let state = Mutex(State())
    private let setTaskCompleted: (Bool) -> Void

    convenience init(_ processing: BGProcessingTask) {
        self.init { success in
            processing.expirationHandler = nil
            processing.setTaskCompleted(success: success)
        }
    }

    init(setTaskCompleted: @escaping (Bool) -> Void) {
        self.setTaskCompleted = setTaskCompleted
    }

    var isComplete: Bool { state.withLock { $0.isComplete } }

    func start(_ body: @escaping @Sendable () async -> Void) {
        state.withLock {
            guard !$0.isComplete else { return }
            $0.task = Task(priority: .utility) { await body() }
        }
    }

    func expire() {
        complete(success: false)
    }

    func complete(success: Bool) {
        let finished = state.withLock { state -> State? in
            guard !state.isComplete else { return nil }
            let previous = state
            state = State(isComplete: true)
            return previous
        }
        guard let finished else { return }
        if !success { finished.task?.cancel() }
        setTaskCompleted(success)
    }
}
