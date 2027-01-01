import Foundation
import Testing
@testable import ReceptorCore
import ReceptorProtocol

struct OwnerFileTests {
    @Test func everyVersionAfterTheOldestOneHasOneUpgradeStep() {
        #expect(OwnerFile.upgradeSteps.count == OwnerFile.currentVersion - OwnerFile.oldestVersion)
    }

    @Test func aFileGoesThroughEachStepAfterItsVersionInOrder() throws {
        let steps: [OwnerFile.UpgradeStep] = [{ $0 + Data("a".utf8) }, { $0 + Data("b".utf8) }]
        func upgrade(from version: Int) throws -> String {
            String(decoding: try OwnerFile.upgrade(Data("-".utf8), from: version, through: steps), as: UTF8.self)
        }

        #expect(try upgrade(from: OwnerFile.oldestVersion) == "-ab")
        #expect(try upgrade(from: OwnerFile.oldestVersion + 1) == "-b")
        #expect(try upgrade(from: OwnerFile.oldestVersion + 2) == "-")
    }

    @Test func theVersionFiveFixtureKeepsEveryChoice() throws {
        let data = try VectorFiles.loadData("owner/owner-v5.json")
        let state = try OwnerFile.parse(data)
        let abilities = Set(IosAbility.allCases)

        #expect(try OwnerFile.findVersion(data) == 5)
        #expect(state == OwnerState(
            hasFinishedWelcome: true,
            pause: .on,
            deviceAbilities: abilities,
            agents: [
                "tk8jd8v9": AgentAccess(record: .build(.askMeFirst), abilities: abilities),
                "p4x9q2mz": AgentAccess(record: .build(.askMeFirst), abilities: [.contacts]),
            ],
            healthConsent: HealthConsent(version: 1, atMs: 1_797_901_200_000)
        ))
        #expect(try OwnerFile.parse(OwnerFile.build(state)) == state)
    }

    @Test func theVersionFiveFixtureKeepsEveryModeAndPause() throws {
        let data = try VectorFiles.loadData("owner/owner-v5-modes.json")
        let modes: [AgentMode] = [.askMeFirst, .readOnly, .careful, .trusted, .autopilot, .fullAccess]
        let abilities: [IosAbility] = [.contacts, .calendar, .reminders, .location, .photos, .files, .motion, .shortcuts]
        var agents: [String: AgentAccess] = [:]
        for (index, mode) in modes.enumerated() {
            agents["agent-\(index)"] = AgentAccess(
                record: .build(mode),
                abilities: Set(abilities.prefix(index + 1)),
                pause: index == 1 ? .paused(atMs: 21) : .on
            )
        }
        agents["custom"] = AgentAccess(
            record: AgentRecord(choice: .custom, settings: AgentMode.careful.settings),
            abilities: [.motion, .shortcuts]
        )
        let expected = OwnerState(
            hasFinishedWelcome: true, pause: .paused(atMs: 42), deviceAbilities: Set(abilities), agents: agents
        )

        #expect(try OwnerFile.parse(data) == expected)
        #expect(try OwnerFile.parse(OwnerFile.build(expected)) == expected)
    }

    @Test func anOutOfDateHealthConsentIsKeptAndAsksAgain() throws {
        let state = try OwnerFile.parse(VectorFiles.loadData("owner/owner-v5.json"))

        #expect(!state.usableDeviceAbilities.contains(.health))
        #expect(!state.canUseHealth(connectionId: "tk8jd8v9"))
        let agreed = state.planHealthConsent(atMs: 1_798_000_000_000, shares: []).after
        #expect(agreed.canUseHealth(connectionId: "tk8jd8v9"))
        #expect(!agreed.canUseHealth(connectionId: "p4x9q2mz"))
    }

    @Test func versionSixDropsOnlyTheChangeSwitch() throws {
        let previous = try VectorFiles.loadData("owner/owner-v5-modes.json")
        let expected = try VectorFiles.loadData("owner/owner-v6.json")
        let saved = try OwnerFile.build(OwnerFile.parse(previous))
        #expect(try OwnerFile.findVersion(saved) == 6)
        #expect(try OwnerFile.parse(saved) == OwnerFile.parse(expected))
        #expect(!String(decoding: saved, as: UTF8.self).contains("canAskToChange"))
    }

    @Test func aBuiltFileCarriesTheCurrentVersion() throws {
        #expect(try OwnerFile.findVersion(OwnerFile.build(.initial)) == OwnerFile.currentVersion)
    }

    @Test(arguments: [0, OwnerFile.oldestVersion - 1, OwnerFile.currentVersion + 1])
    func anyOtherVersionIsRefused(version: Int) {
        #expect(throws: OwnerFileError.otherVersion(version)) {
            try OwnerFile.parse(Data(#"{"version":\#(version),"state":{}}"#.utf8))
        }
    }

    @Test func aFileWithoutAVersionIsRefused() {
        #expect(throws: OwnerFileError.otherVersion(nil)) {
            try OwnerFile.parse(Data(#"{"hasFinishedWelcome":true}"#.utf8))
        }
    }
}
