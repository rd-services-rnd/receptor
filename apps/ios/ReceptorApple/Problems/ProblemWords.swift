import ReceptorCore
import ReceptorProtocol

struct ProblemWords: Equatable, Sendable {
    let title: String
    let text: String

    static let openToReconnect = "Open Receptor to reconnect them."
    static let accessOff = "iOS access is off"
    static let noticesOff = "Notifications are off, so requests can’t reach you."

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
