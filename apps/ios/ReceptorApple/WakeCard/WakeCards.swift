import Foundation
import ReceptorCore
import UIKit

@MainActor
final class WakeCards {
    private let wake: PushWake
    private let screen: any WakeCardScreen
    private let isPaused: @MainActor () -> Bool
    private let isInFront: @MainActor () -> Bool
    private let clock: any Clock
    private let buildHold: @MainActor () -> BackgroundGrace
    private let buildCardHold: @MainActor () -> BackgroundGrace
    private var deck = WakeCardDeck()
    private var lastAction: Task<Void, Never>?

    init(
        wake: PushWake,
        screen: any WakeCardScreen = LiveCardScreen(),
        clock: any Clock = SystemClock(),
        buildHold: @escaping @MainActor () -> BackgroundGrace = PushWake.buildStartHold,
        buildCardHold: @escaping @MainActor () -> BackgroundGrace = { BackgroundGrace(endMarginMs: 0) },
        isPaused: @escaping @MainActor () -> Bool,
        isInFront: @escaping @MainActor () -> Bool = { UIApplication.shared.applicationState == .active }
    ) {
        self.wake = wake
        self.screen = screen
        self.clock = clock
        self.buildHold = buildHold
        self.buildCardHold = buildCardHold
        self.isPaused = isPaused
        self.isInFront = isInFront
    }

    static func remove(_ card: StartedCard, from screen: any WakeCardScreen = LiveCardScreen()) async {
        await screen.perform(.end(cardId: card.cardId, last: nil, removeAtMs: nil))
    }

    func watchForeground() {
        NotificationCenter.default.addObserver(
            forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main
        ) { [weak self] _ in
            Task { @MainActor in await self?.clear() }
        }
    }

    func handleStart(_ card: StartedCard) async {
        guard !wake.isBlocked() else {
            await Self.remove(card, from: screen)
            return
        }
        let cardHold = buildCardHold()
        let stayMs = cardHold.begin { AppLog.record(.wakeCardOutOfTime) }
        defer { cardHold.end() }
        guard let start = WakeStart.parse(wakeId: card.wakeId, sentAtMs: card.sentAtMs, deadlineMs: card.deadlineMs) else {
            AppLog.record(.wakeCardUnreadable)
            await Self.remove(card, from: screen)
            return
        }
        let nowMs = clock.nowMs()
        let (kind, actions) = deck.start(
            start, cardId: card.cardId, place: findPlace(), freshUntilMs: nowMs + stayMs, atMs: nowMs
        )
        guard kind != .repeated else {
            return
        }
        wake.recordReceived(start.signal, sentAtMs: start.sentAtMs)
        guard kind == .wake else {
            AppLog.record(.wakeCardLate)
            await perform(actions)
            return
        }
        let shown = Task { await perform(actions) }
        let outcome = await wake.answer(start.signal, hold: buildHold())
        await shown.value
        await perform(deck.finish(cardId: card.cardId, outcome: outcome, atMs: clock.nowMs()))
    }

    var isShown: Bool {
        deck.isShown
    }

    func showUse(agentName: String?, ability: IosAbility?, isPopUp: Bool = false) async {
        await perform(deck.use(agentName: agentName, ability: ability, isPopUp: isPopUp))
    }

    func clear() async {
        await perform(deck.clear())
    }

    private func findPlace() -> WakeCardPlace {
        if isPaused() {
            return .paused
        }
        return isInFront() ? .inFront : .background
    }

    private func perform(_ actions: [WakeCardAction]) async {
        guard !actions.isEmpty else {
            return
        }
        let previous = lastAction
        let current = Task { [screen] in
            await previous?.value
            for action in actions {
                await screen.perform(action)
            }
        }
        lastAction = current
        await current.value
    }
}
