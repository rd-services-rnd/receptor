import ReceptorCore
import ReceptorProtocol

struct ProblemWords: Equatable, Sendable {
    let title: String
    let text: String

    static let openToReconnect = "Open Receptor to reconnect them."
    static let accessOff = "iOS access is off"
    static let noticesOff = "Notifications are off. Open Receptor to check for new requests."

    static let noticesOffer = ProblemWords(
        title: "Know when an agent needs you",
        text: "Receptor can notify you when an agent needs an answer."
    )

    static func find(_ concern: ProblemConcern, facts: ProblemFacts, deviceNoun: String) -> ProblemWords? {
        switch concern {
        case .phoneNotLinked: facts.link == .notLinked ? buildNotLinked(deviceNoun: deviceNoun) : nil
        case .agentSignedOut: facts.signedOut.isEmpty ? nil : buildSignedOut(facts.signedOut.map(\.name), deviceNoun: deviceNoun)
        case .iosAccessOff: facts.accessOff.isEmpty ? nil : buildAccessOff(facts.accessOff)
        case .activityChanged: facts.alteration.map { _ in activityChanged }
        case .usageLimit: facts.usagePause.map(buildUsageLimit)
        }
    }

    static func buildNotLinked(deviceNoun: String) -> ProblemWords {
        ProblemWords(title: "This \(deviceNoun) isn’t linked any more", text: "Agents can’t reach it until you link it again.")
    }

    static func buildSignedOut(_ agentNames: [String], deviceNoun: String) -> ProblemWords {
        ProblemWords(
            title: "\(NameList.build(agentNames)) can’t reach this \(deviceNoun)",
            text: agentNames.count == 1 ? "Its sign-in didn’t finish or has ended." : openToReconnect
        )
    }

    static func buildAccessOff(_ abilities: [IosAbility]) -> ProblemWords {
        ProblemWords(
            title: "\(accessOff) for \(NameList.build(abilities.map(\.label)))",
            text: abilities.count == 1 ? "Agents can’t use it until you allow it." : "Agents can’t use them until you allow them."
        )
    }

    static func buildRefused(_ ability: IosAbility) -> ProblemWords {
        ProblemWords(
            title: buildRefusedTitle([ability]),
            text: "You can allow access in Settings or connect without sharing it."
        )
    }

    static func buildRefused(_ abilities: [IosAbility], others: [IosAbility]) -> ProblemWords {
        let rest = others.count == 1 ? others[0].ownedName : "the others"
        let sharing = others.isEmpty ? "" : " You can still share \(rest)."
        return ProblemWords(title: buildRefusedTitle(abilities), text: "You can allow access in Settings.\(sharing)")
    }

    private static func buildRefusedTitle(_ abilities: [IosAbility]) -> String {
        "Receptor can’t access \(NameList.build(abilities.map(\.ownedName)))"
    }

    static let activityChanged = ProblemWords(
        title: "Activity was changed",
        text: "Some entries may be wrong or missing. If you didn’t expect this, disconnect your agents."
    )

    static func buildRefreshOff(deviceNoun: String) -> ProblemWords {
        ProblemWords(title: "Background App Refresh is off", text: "Agents can reach this \(deviceNoun) only while Receptor is open.")
    }

    static func buildUsageLimit(_ pause: UsagePause) -> ProblemWords {
        let time = TimeText.buildClock(pause.resetAtMs)
        return switch pause.limit {
        case .requestsPerDay:
            ProblemWords(title: "Daily limit reached", text: "Receptor address paused until \(time).")
        case .bytesPerMonth:
            ProblemWords(
                title: "Monthly data limit reached",
                text: "Receptor address paused until \(time) on \(TimeText.buildDay(pause.resetAtMs))."
            )
        }
    }
}
