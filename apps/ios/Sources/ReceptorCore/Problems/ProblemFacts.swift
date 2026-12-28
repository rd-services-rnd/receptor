public struct NamedAgent: Equatable, Sendable {
    public let id: String
    public let name: String

    public init(id: String, name: String) {
        self.id = id
        self.name = name
    }
}

public struct ProblemFacts: Equatable, Sendable {
    public static let none = ProblemFacts(link: .unknown, signedOut: [], accessOff: [])

    public let link: LinkReading
    public let signedOut: [NamedAgent]
    public let accessOff: [IosAbility]
    public let isLowPowerOn: Bool
    public let backgroundRefresh: BackgroundRefresh
    public let alteration: ActivityAlteration?
    public let usagePause: UsagePause?

    public init(
        link: LinkReading,
        signedOut: [NamedAgent],
        accessOff: [IosAbility],
        isLowPowerOn: Bool = false,
        backgroundRefresh: BackgroundRefresh = .on,
        alteration: ActivityAlteration? = nil,
        usagePause: UsagePause? = nil
    ) {
        self.link = link
        self.signedOut = signedOut
        self.accessOff = accessOff
        self.isLowPowerOn = isLowPowerOn
        self.backgroundRefresh = backgroundRefresh
        self.alteration = alteration
        self.usagePause = usagePause
    }

    public func with(_ file: ProblemsFile, nowMs: Int64) -> ProblemFacts {
        ProblemFacts(
            link: link,
            signedOut: signedOut,
            accessOff: accessOff,
            isLowPowerOn: isLowPowerOn,
            backgroundRefresh: backgroundRefresh,
            alteration: file.activityCheck?.alteration,
            usagePause: file.usagePause.flatMap { $0.isActive(nowMs: nowMs) ? $0 : nil }
        )
    }

    public var problems: Set<OwnerProblem> {
        var found = Set(signedOut.map { OwnerProblem(.agentSignedOut, subject: $0.id) })
        found.formUnion(accessOff.map { OwnerProblem(.iosAccessOff, subject: $0.key) })
        if link == .notLinked {
            found.insert(OwnerProblem(.phoneNotLinked))
        }
        if let alteration {
            found.insert(alteration.problem)
        }
        if let usagePause {
            found.insert(usagePause.problem)
        }
        return found
    }

    public func toReading(lastUsagePause: UsagePause?) -> ProblemReading {
        ProblemReading(
            current: problems,
            unknown: link == .unknown ? [.phoneNotLinked] : [],
            endedAtMs: lastUsagePause.map { [$0.problem: $0.resetAtMs] } ?? [:]
        )
    }
}
