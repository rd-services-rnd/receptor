import ReceptorCore
import UIKit

@MainActor
final class RequestNoticeWatch {
    private let post: @MainActor (RequestNotice) async -> Void
    private let removeAll: @MainActor () -> Void
    private let isInFront: @MainActor () -> Bool
    private let findShownAskId: @MainActor () -> String?
    private let presentGraceMs: Int64
    private var unannounced: CommandAsk?
    private var waiting: Task<Void, Never>?

    init(
        post: @escaping @MainActor (RequestNotice) async -> Void,
        removeAll: @escaping @MainActor () -> Void,
        isInFront: @escaping @MainActor () -> Bool,
        findShownAskId: @escaping @MainActor () -> String?,
        presentGraceMs: Int64 = RequestNotice.presentGraceMs
    ) {
        self.post = post
        self.removeAll = removeAll
        self.isInFront = isInFront
        self.findShownAskId = findShownAskId
        self.presentGraceMs = presentGraceMs
    }

    func watchLeaving(centre: NotificationCenter = .default) {
        centre.addObserver(
            forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main
        ) { [weak self] _ in
            Task { @MainActor in await self?.announce() }
        }
    }

    func handleAskChange(_ request: CommandAsk?) {
        waiting?.cancel()
        unannounced = request
        guard let request else {
            removeAll()
            return
        }
        waiting = Task {
            guard await hasWaitedUnlessReplaced() else { return }
            if RequestNotice.shouldPost(isActive: isInFront(), shownAskId: findShownAskId(), requestId: request.id) {
                await announce()
            }
        }
    }

    func announce() async {
        guard let request = unannounced else { return }
        unannounced = nil
        await post(RequestNotice.build(request, deviceNoun: DeviceWord.noun))
    }

    private func hasWaitedUnlessReplaced() async -> Bool {
        do {
            try await Task.sleep(for: .milliseconds(presentGraceMs))
            return true
        } catch {
            return false
        }
    }
}
