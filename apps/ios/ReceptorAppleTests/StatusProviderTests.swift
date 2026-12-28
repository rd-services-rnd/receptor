import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

struct StatusProviderTests {
    private func build(
        _ state: OwnerState, access: [IosAbility: any IosAccessSource] = [:],
        settings: PhotoSearchSettings = PhotoSearchSettings()
    ) -> StatusProvider {
        StatusProvider(
            readOwnerState: { state },
            listConnections: { [OwnerFixture.buildConnection()] },
            accessSources: access,
            version: "0.1.0",
            environment: CapabilityFixture.buildEnvironment(),
            readPhotoSearch: { settings }
        )
    }

    @Test func statusGivesTheCallersModeKeysAndWhatItMayUse() async throws {
        let state = OwnerFixture.buildState(device: [.contacts, .photos], agent: [.contacts, .location])

        let outcome = try await CapabilityFixture.run(build(state), "status")

        #expect(outcome == .ok(
            "access: on\nmode: careful\ncode: none\ninternet: off\nyou: Claude on the laptop (Careful)\n"
                + "abilities: contacts\nphoto_search: photo subject search: off, photo text search: off\nchanges: off\nmore: receptor status --all\n"
        ))
    }

    @Test func statusAllAddsTheVersionAndListsNoOtherConnections() async throws {
        let outcome = try await CapabilityFixture.run(build(OwnerFixture.buildState(device: [], agent: [])), "status --all")

        #expect(outcome == .ok(
            "access: on\nmode: careful\ncode: none\ninternet: off\nyou: Claude on the laptop (Careful)\n"
                + "abilities: none\nphoto_search: photo subject search: off, photo text search: off\nchanges: off\nversion: 0.1.0\n"
        ))
    }

    @Test(arguments: [
        (false, false, "photo subject search: off, photo text search: off"),
        (true, false, "photo subject search: on, photo text search: off"),
        (false, true, "photo subject search: off, photo text search: on"),
        (true, true, "photo subject search: on, photo text search: on"),
    ])
    func statusReportsBothPhotoSwitches(subject: Bool, text: Bool, expected: String) async throws {
        let provider = build(OwnerFixture.buildState(), settings: PhotoSearchSettings(isSubjectOn: subject, isTextOn: text))
        let plain = try await CapabilityFixture.run(provider, "status --fields photo_search")
        let json = try await CapabilityFixture.run(provider, "status --fields photo_search --json")
        #expect(plain == .ok("photo_search: \(expected)\n"))
        #expect(json == .ok("{\"photo_search\":\"\(expected)\"}\n"))
    }

    @Test func statusSaysPausedTrueForAPausedAgent() async throws {
        let state = OwnerFixture.buildState(pause: .paused(atMs: 1), agentPause: .paused(atMs: 1))

        let outcome = try await CapabilityFixture.run(build(state), "status --json --fields access,paused")

        #expect(outcome == .ok("{\"access\":\"paused\",\"paused\":true}\n"))
    }

    @Test func statusForAConnectionWithNoAgentRecordGivesNoModeKeys() async throws {
        let state = OwnerState(hasFinishedWelcome: true, pause: .on, deviceAbilities: [.contacts], agents: [:])

        let outcome = try await CapabilityFixture.run(build(state), "status")

        #expect(outcome == .ok("access: on\nabilities: none\nphoto_search: photo subject search: off, photo text search: off\nmore: receptor status --all\n"))
    }

    @Test(arguments: [nil, HealthConsent(version: 0, atMs: 1)])
    func healthWithoutACurrentConsentIsOffAsInTheGate(consent: HealthConsent?) async throws {
        let state = OwnerFixture.buildState(device: [.contacts, .health], agent: [.contacts, .health], healthConsent: consent)

        let status = try await CapabilityFixture.run(build(state), "status --json --fields abilities")
        let access: [IosAbility: any IosAccessSource] = [.health: FakeContactsSource(access: FakeAccess(.asked), cards: [])]
        let perms = try await CapabilityFixture.run(build(state, access: access), "perms")

        #expect(status == .ok("{\"abilities\":\"contacts\"}\n"))
        #expect(perms.output.hasSuffix("health\tApple Health\tunknown\toff\ton\n"))
    }

    @Test func permsNeverSayNotAskedToAnOwnerWhoAnsweredAboutNotifications() async throws {
        let centre = FakeNoticeCentre()
        for (permission, word) in [(NoticePermission.allowed, "granted"), (.refused, "denied")] {
            centre.setPermission(permission)
            let access: [IosAbility: any IosAccessSource] = [.agentNotifications: NoticeAccessSource(centre: centre)]

            let outcome = try await CapabilityFixture.run(build(OwnerFixture.buildState(), access: access), "perms --fields ability,access")

            #expect(outcome.output.contains("agent_notifications\t\(word)\n"))
        }
    }

    @Test func permsShowIosAccessNextToTheOwnersChoices() async throws {
        let state = OwnerFixture.buildState(device: [.contacts], agent: [])
        let access: [IosAbility: any IosAccessSource] = [
            .contacts: FakeContactsSource(access: FakeAccess(.limited), cards: []),
            .files: NoIosPermission(),
            .location: FakeContactsSource(access: FakeAccess(.notAsked), cards: []),
            .motion: FakeContactsSource(access: FakeAccess(.notOnDevice), cards: []),
            .health: FakeContactsSource(access: FakeAccess(.asked), cards: []),
        ]

        let outcome = try await CapabilityFixture.run(build(state, access: access), "perms")

        #expect(outcome == .ok(
            "ability\tname\taccess\tphone\tagent\n"
                + "contacts\tContacts\tlimited\ton\toff\n"
                + "location\tLocation\tnot-asked\toff\toff\n"
                + "files\tFiles\tgranted\toff\toff\n"
                + "health\tApple Health\tunknown\toff\toff\n"
        ))
    }
}
