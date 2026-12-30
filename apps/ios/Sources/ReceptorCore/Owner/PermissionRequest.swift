public struct PermissionRequest: Codable, Sendable, Equatable, OwnerRequest {
    public static let mostAbilities = 3

    public let id: String
    public let connectionId: String
    public let abilities: [IosAbility]
    public let words: RequestWords
    public let expiresAtMs: Int64
    public let declined: [IosAbility]
    public let answeredAtMs: Int64?

    public init(id: String, connectionId: String, abilities: [IosAbility], words: RequestWords, askedAtMs: Int64) {
        self.init(
            id: id,
            connectionId: connectionId,
            abilities: abilities,
            words: words,
            expiresAtMs: askedAtMs + OwnerRequestTimes.openMs,
            declined: [],
            answeredAtMs: nil
        )
    }

    private init(
        id: String,
        connectionId: String,
        abilities: [IosAbility],
        words: RequestWords,
        expiresAtMs: Int64,
        declined: [IosAbility],
        answeredAtMs: Int64?
    ) {
        self.id = id
        self.connectionId = connectionId
        self.abilities = abilities
        self.words = words
        self.expiresAtMs = expiresAtMs
        self.declined = declined
        self.answeredAtMs = answeredAtMs
    }

    public var isAnswered: Bool {
        answeredAtMs != nil
    }

    public var isDeclined: Bool {
        !declined.isEmpty
    }

    var isWhollyDeclined: Bool {
        abilities.allSatisfy(declined.contains)
    }

    func asking(for abilities: [IosAbility]) -> PermissionRequest {
        PermissionRequest(
            id: id, connectionId: connectionId, abilities: abilities, words: words,
            expiresAtMs: expiresAtMs, declined: declined, answeredAtMs: answeredAtMs
        )
    }

    func answering(declined: [IosAbility], atMs: Int64) -> PermissionRequest {
        PermissionRequest(
            id: id, connectionId: connectionId, abilities: abilities, words: words,
            expiresAtMs: expiresAtMs, declined: declined, answeredAtMs: atMs
        )
    }
}

public enum PermissionRequestDecision: Sendable, Equatable {
    case ask(PermissionRequest)
    case waiting(PermissionRequest)
    case busy
    case declined(turnedDown: [IosAbility], notAsked: [IosAbility])
}

public struct PermissionRequestLog: VersionedFileContent {
    public static let currentVersion = 1
    public static let empty = PermissionRequestLog(requests: [])

    public let requests: [PermissionRequest]

    public init(requests: [PermissionRequest]) {
        self.requests = requests
    }

    public func listOpen(nowMs: Int64) -> [PermissionRequest] {
        requests.listOpen(nowMs: nowMs)
    }

    public func decide(_ wanted: PermissionRequest, nowMs: Int64) -> PermissionRequestDecision {
        let own = requests.filter { $0.connectionId == wanted.connectionId }
        if let open = own.first(where: { $0.isOpen(nowMs: nowMs) }) {
            return wanted.abilities.allSatisfy(open.abilities.contains) ? .waiting(open) : .busy
        }
        let quieting = own.filter { $0.isQuieting(nowMs: nowMs) }
        let turnedDown = IosAbility.allCases.filter { ability in quieting.contains { $0.declined.contains(ability) } }
        let left = wanted.abilities.filter { !turnedDown.contains($0) }
        guard !left.isEmpty, !quieting.contains(where: \.isWhollyDeclined) else {
            return .declined(turnedDown: turnedDown, notAsked: left)
        }
        return .ask(wanted.asking(for: left))
    }

    public func adding(_ request: PermissionRequest, nowMs: Int64) -> PermissionRequestLog {
        PermissionRequestLog(requests: requests.adding(request, nowMs: nowMs))
    }

    public func answering(requestId: String, declined: [IosAbility], atMs: Int64) -> PermissionRequestLog {
        PermissionRequestLog(requests: requests.map { $0.id == requestId ? $0.answering(declined: declined, atMs: atMs) : $0 })
    }

    public func removing(connectionId: String) -> PermissionRequestLog {
        PermissionRequestLog(requests: requests.filter { $0.connectionId != connectionId })
    }

    public func removingMet(nowMs: Int64, canUse: (_ connectionId: String, IosAbility) -> Bool) -> PermissionRequestLog {
        PermissionRequestLog(requests: requests.filter { request in
            !request.isOpen(nowMs: nowMs) || !request.abilities.allSatisfy { canUse(request.connectionId, $0) }
        })
    }
}
