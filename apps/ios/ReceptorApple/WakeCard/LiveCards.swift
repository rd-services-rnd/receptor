import ActivityKit
import Foundation
import ReceptorCore

protocol WakeCardScreen: Sendable {
    func perform(_ action: WakeCardAction) async
}

struct LiveCardScreen: WakeCardScreen {
    static let popUpSoundFile = "SilentPopUp.caf"

    func perform(_ action: WakeCardAction) async {
        switch action {
        case .show(let cardId, let state, let staleAtMs, let isPopUp):
            await Self.find(cardId)?.update(
                ActivityContent(state: state, staleDate: TimeText.toDate(staleAtMs)),
                alertConfiguration: isPopUp ? await Self.buildPopUp(state) : nil
            )
        case .end(let cardId, let last, let removeAtMs):
            await Self.find(cardId)?.end(
                last.map { ActivityContent(state: $0, staleDate: nil) },
                dismissalPolicy: removeAtMs.map { .after(TimeText.toDate($0)) } ?? .immediate
            )
        }
    }

    @MainActor
    private static func buildPopUp(_ state: WakeCardState) -> AlertConfiguration {
        let text = WakeCardText.build(state, isStale: false, deviceName: DeviceWord.model)
        return AlertConfiguration(title: "\(text.title)", body: "\(text.ability?.label ?? "")", sound: .named(popUpSoundFile))
    }

    private static func find(_ cardId: String) -> Activity<WakeAttributes>? {
        guard let activity = Activity<WakeAttributes>.activities.first(where: { $0.id == cardId }) else {
            AppLog.record(.wakeCardMissing)
            return nil
        }
        return activity
    }
}

struct StartedCard: Sendable {
    let cardId: String
    let wakeId: String
    let sentAtMs: Int64
    let deadlineMs: Int64
}

@MainActor
final class LiveCards {
    var onFactsChange: ((LiveActivityFacts) -> Void)?
    private(set) var facts = LiveActivityFacts() {
        didSet {
            if facts != oldValue { onFactsChange?(facts) }
        }
    }

    func watch(isPushAvailable: Bool, onStart: @escaping @MainActor @Sendable (StartedCard) -> Void) {
        Task.detached(priority: .userInitiated) {
            for activity in Activity<WakeAttributes>.activities {
                await Self.report(activity, to: onStart)
            }
            for await activity in Activity<WakeAttributes>.activityUpdates {
                await Self.report(activity, to: onStart)
            }
        }
        guard isPushAvailable else {
            return
        }
        Task.detached(priority: .utility) { [weak self] in
            let authorization = ActivityAuthorizationInfo()
            await self?.keepAllowed(authorization.areActivitiesEnabled)
            for await isAllowed in authorization.activityEnablementUpdates {
                await self?.keepAllowed(isAllowed)
            }
        }
        Task.detached(priority: .utility) { [weak self] in
            if let token = Activity<WakeAttributes>.pushToStartToken {
                await self?.keepStartToken(token)
            }
            for await token in Activity<WakeAttributes>.pushToStartTokenUpdates {
                await self?.keepStartToken(token)
            }
        }
    }

    private nonisolated static func report(
        _ activity: Activity<WakeAttributes>,
        to onStart: @MainActor @Sendable (StartedCard) -> Void
    ) async {
        guard activity.activityState == .active || activity.activityState == .stale else {
            return
        }
        let attributes = activity.attributes
        await onStart(StartedCard(
            cardId: activity.id,
            wakeId: attributes.wakeId,
            sentAtMs: attributes.sentAtMs,
            deadlineMs: attributes.deadlineMs
        ))
    }

    private func keepAllowed(_ isAllowed: Bool) {
        facts.isAllowed = isAllowed
    }

    private func keepStartToken(_ token: Data) {
        facts.startToken = token
    }
}
