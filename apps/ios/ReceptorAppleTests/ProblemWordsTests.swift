import ReceptorCore
import ReceptorProtocol
import SwiftUI
import Testing
@testable import Receptor

@MainActor
struct ProblemWordsTests {
    private static let resetAtMs: Int64 = 1_700_000_000_000
    private static let claude = NamedAgent(id: "c1", name: "Claude")
    private static let codex = NamedAgent(id: "c2", name: "Codex")

    @Test(arguments: ["phone", "iPad"])
    func aDeviceThatIsNotLinkedIsNamed(noun: String) {
        #expect(ProblemWords.buildNotLinked(deviceNoun: noun) == ProblemWords(
            title: "This \(noun) isn’t linked any more",
            text: "Agents can’t reach it until you link it again."
        ))
    }

    @Test func signedOutAgentsAreNamedTogether() {
        #expect(ProblemWords.buildSignedOut(["Claude"], deviceNoun: "phone") == ProblemWords(
            title: "Claude can’t reach this phone",
            text: "Its sign-in didn’t finish or has ended."
        ))
        #expect(ProblemWords.buildSignedOut(["Claude", "Codex"], deviceNoun: "phone") == ProblemWords(
            title: "\(NameList.build(["Claude", "Codex"])) can’t reach this phone",
            text: "Open Receptor to reconnect them."
        ))
    }

    @Test func abilitiesIosRefusesAreNamedTogether() {
        #expect(ProblemWords.buildAccessOff([.location]) == ProblemWords(
            title: "iOS access is off for Location",
            text: "Agents can’t use it until you allow it."
        ))
        #expect(ProblemWords.buildAccessOff([.contacts, .location]) == ProblemWords(
            title: "iOS access is off for \(NameList.build(["Contacts", "Location"]))",
            text: "Agents can’t use them until you allow them."
        ))
    }

    @Test func anAbilityIosRefusesAtSignInCanBeLeftOut() {
        #expect(ProblemWords.buildRefused(.calendar) == ProblemWords(
            title: "Receptor can’t access your calendar",
            text: "You can allow access in Settings or connect without sharing it."
        ))
        #expect(ProblemWords.buildRefused([.calendar], others: [.contacts, .reminders]).text
            == "You can allow access in Settings. You can still share the others.")
        #expect(ProblemWords.buildRefused([.contacts], others: [.calendar]).text
            == "You can allow access in Settings. You can still share your calendar.")
        #expect(ProblemWords.buildRefused([.calendar], others: []) == ProblemWords(
            title: "Receptor can’t access your calendar", text: "You can allow access in Settings."
        ))
        #expect(ProblemWords.buildRefused(.motion).title == "Receptor can’t access your motion and fitness data")
        #expect(ProblemWords.buildRefused(.health).title == "Receptor can’t access Apple Health")
    }

    @Test func aUsageLimitSaysWhenItEnds() {
        let time = TimeText.buildClock(Self.resetAtMs)
        #expect(ProblemWords.buildUsageLimit(UsagePause(limit: .requestsPerDay, resetAtMs: Self.resetAtMs)) == ProblemWords(
            title: "Daily limit reached",
            text: "Receptor address paused until \(time)."
        ))
        #expect(ProblemWords.buildUsageLimit(UsagePause(limit: .bytesPerMonth, resetAtMs: Self.resetAtMs)) == ProblemWords(
            title: "Monthly data limit reached",
            text: "Receptor address paused until \(time) on \(TimeText.buildDay(Self.resetAtMs))."
        ))
    }

    @Test(arguments: ["phone", "iPad"])
    func backgroundAppRefreshOffSaysWhatItDoesToAgents(noun: String) {
        #expect(ProblemWords.buildRefreshOff(deviceNoun: noun) == ProblemWords(
            title: "Background App Refresh is off",
            text: "Agents can reach this \(noun) only while Receptor is open."
        ))
    }

    @Test func theNoticeOfEachKindCarriesTheWordsOfItsCard() {
        let pause = UsagePause(limit: .requestsPerDay, resetAtMs: Self.resetAtMs)
        let facts = ProblemFacts(
            link: .notLinked,
            signedOut: [Self.claude, Self.codex],
            accessOff: [.location],
            alteration: ActivityAlteration(firstBadSeq: 1),
            usagePause: pause
        )
        let due = Dictionary(uniqueKeysWithValues: ProblemConcern.allCases.map { ($0, Self.resetAtMs - 1) })
        let notices = ProblemNotice.list(due, facts: facts, deviceNoun: "phone")
        let words = Dictionary(uniqueKeysWithValues: notices.map { ($0.concern, $0.words) })

        #expect(words == [
            .phoneNotLinked: .buildNotLinked(deviceNoun: "phone"),
            .agentSignedOut: .buildSignedOut(["Claude", "Codex"], deviceNoun: "phone"),
            .iosAccessOff: .buildAccessOff([.location]),
            .activityChanged: .activityChanged,
            .usageLimit: .buildUsageLimit(pause),
        ])
        #expect(Set(notices.map(\.id)).count == ProblemConcern.allCases.count)
    }

    @Test func onlySharedAbilitiesIosDeniedAreReportedAndNeverHealth() {
        let shared: Set<IosAbility> = [.contacts, .calendar, .location, .photos, .health, .reminders]
        let access: [IosAbility: IosAccess] = [
            .contacts: .limited, .calendar: .writeOnly, .location: .denied, .photos: .restricted,
            .health: .denied, .reminders: .notAsked, .motion: .denied,
        ]

        let reading = DeviceReading.build(state: OwnerFixture.buildState(device: shared), agents: [], link: .linked, isLowPowerOn: true, backgroundRefresh: .off) { access[$0] }

        #expect(reading.facts.accessOff == [.location])
        #expect(reading.facts.isLowPowerOn)
        #expect(reading.facts.backgroundRefresh == .off)
        #expect(reading.canTell)
    }

    @Test func nothingIsToldWhilePausedOrBeforeTheWelcomeIsFinished() {
        let paused = DeviceReading.build(state: OwnerFixture.buildState(pause: .paused(atMs: 1)), agents: [], link: .linked, isLowPowerOn: true, backgroundRefresh: .off) { _ in nil }
        let fresh = DeviceReading.build(state: .initial, agents: [], link: .noAddress, isLowPowerOn: true, backgroundRefresh: .off) { _ in nil }

        #expect(!paused.canTell)
        #expect(!fresh.canTell)
    }
}
