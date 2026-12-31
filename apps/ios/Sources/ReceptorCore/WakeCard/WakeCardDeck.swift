public enum WakeCardAction: Equatable, Sendable {
    case show(cardId: String, state: WakeCardState, staleAtMs: Int64, isPopUp: Bool = false)
    case end(cardId: String, last: WakeCardState?, removeAtMs: Int64?)

    static func remove(_ cardId: String) -> WakeCardAction {
        .end(cardId: cardId, last: nil, removeAtMs: nil)
    }
}

public enum WakeCardPlace: Equatable, Sendable {
    case background
    case inFront
    case paused
}

public struct WakeCardDeck: Equatable, Sendable {
    public enum Start: Equatable, Sendable {
        case repeated
        case late
        case wake
    }

    private struct Shown: Equatable {
        let cardId: String
        let state: WakeCardState
    }

    static let missedShownMs: Int64 = 60_000

    private var seenCardIds: Set<String> = []
    private var waitingCardIds: Set<String> = []
    private var shown: Shown?
    private var freshUntilMs: Int64 = 0

    public init() {}

    public var isShown: Bool {
        shown != nil
    }

    public mutating func start(
        _ start: WakeStart,
        cardId: String,
        place: WakeCardPlace,
        freshUntilMs: Int64,
        atMs nowMs: Int64
    ) -> (Start, [WakeCardAction]) {
        guard seenCardIds.insert(cardId).inserted else {
            return (.repeated, [])
        }
        guard !start.isLate(atMs: nowMs) else {
            return (.late, [.remove(cardId)])
        }
        waitingCardIds.insert(cardId)
        guard place == .background else {
            return (.wake, [.remove(cardId)])
        }
        let earlier = shown
        let state = earlier?.state ?? .connecting
        shown = Shown(cardId: cardId, state: state)
        self.freshUntilMs = max(self.freshUntilMs, freshUntilMs)
        let removal = earlier.map { [WakeCardAction.remove($0.cardId)] } ?? []
        return (.wake, removal + [.show(cardId: cardId, state: state, staleAtMs: self.freshUntilMs)])
    }

    public mutating func use(agentName: String?, ability: IosAbility?, isPopUp: Bool = false) -> [WakeCardAction] {
        guard let shown else {
            return []
        }
        let next = WakeCardState.using(agentName: agentName, ability: ability)
        let isSameAgent = next.agentName == shown.state.agentName
        let state = ability == nil && isSameAgent ? WakeCardState.using(agentName: agentName, ability: shown.state.ability) : next
        guard state != shown.state || isPopUp else {
            return []
        }
        self.shown = Shown(cardId: shown.cardId, state: state)
        return [.show(cardId: shown.cardId, state: state, staleAtMs: freshUntilMs, isPopUp: isPopUp)]
    }

    public mutating func finish(cardId: String, outcome: PushWakeOutcome?, atMs nowMs: Int64) -> [WakeCardAction] {
        waitingCardIds.remove(cardId)
        guard waitingCardIds.isEmpty, let shown else {
            return []
        }
        self.shown = nil
        guard shown.state.phase == .connecting, outcome == nil || outcome == .failed else {
            return [.remove(shown.cardId)]
        }
        return [.end(cardId: shown.cardId, last: .missed, removeAtMs: nowMs + Self.missedShownMs)]
    }

    public mutating func clear() -> [WakeCardAction] {
        guard let shown else {
            return []
        }
        self.shown = nil
        return [.remove(shown.cardId)]
    }
}
