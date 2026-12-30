import Foundation
import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct PermissionRequestTests {
    private func listStates(_ outcome: CommandOutcome) throws -> [String] {
        try outcome.output.split(separator: "\n").map { line in
            let fields = try JsonValue.parseData(Data(line.utf8)).objectValue ?? [:]
            return "\(fields["ability"]?.stringValue ?? "") \(fields["state"]?.stringValue ?? "")"
        }
    }

    @Test func askingShowsTheOwnerOnceAndRecordsIt() async throws {
        let fixture = PermissionRequestFixture(try AskOnSwitchFixture())
        defer { fixture.access.temporary.delete() }

        let first = try await fixture.ask("calendar")
        let second = try await fixture.ask("calendar")

        #expect(first.output.contains("\"expires\":"))
        #expect(try listStates(first) == ["calendar waiting"])
        #expect(second == first)
        #expect(fixture.model.openRequests.count == 1)
        #expect(fixture.listAudit() == ["c1 perms.request calendar: to plan the week ok"])
        #expect(fixture.access.model.state.usableDeviceAbilities.isEmpty)
        #expect(fixture.access.totalAsks == 0)
    }

    @Test func whatTheAgentCanUseAlreadyIsOnAndIsNotAskedFor() async throws {
        let fixture = PermissionRequestFixture(try AskOnSwitchFixture(.granted), agents: ["c1": [.calendar]], device: [.calendar])
        defer { fixture.access.temporary.delete() }

        #expect(try listStates(try await fixture.ask("calendar")) == ["calendar on"])
        #expect(fixture.model.openRequests.isEmpty)
        #expect(try listStates(try await fixture.ask("photos", "calendar")) == ["photos waiting", "calendar on"])
        #expect(fixture.model.openRequests.map(\.abilities) == [[.photos]])
    }

    @Test func anAbilityThatOnlyIosHoldsBackIsAskedFor() async throws {
        let fixture = PermissionRequestFixture(try AskOnSwitchFixture(), agents: ["c1": [.calendar]], device: [.calendar])
        defer { fixture.access.temporary.delete() }

        #expect(try listStates(try await fixture.ask("calendar")) == ["calendar waiting"])
        let request = try #require(fixture.model.openRequests.first)

        #expect(await fixture.model.accept(request, abilities: [.calendar]) == .proven)
        #expect(fixture.access.countAsks(.calendar) == 1)
        #expect(try listStates(try await fixture.ask("calendar")) == ["calendar on"])
    }

    @Test func onlyTheAgentThatAskedGetsIt() async throws {
        let fixture = PermissionRequestFixture(try AskOnSwitchFixture(), agents: ["c1": [], "c2": [.calendar]])
        defer { fixture.access.temporary.delete() }
        _ = try await fixture.ask("calendar")
        let request = try #require(fixture.model.openRequests.first)

        #expect(await fixture.model.accept(request, abilities: [.calendar]) == .proven)

        let state = fixture.access.model.state
        #expect(state.usableDeviceAbilities == [.calendar])
        #expect(state.findAgent("c1")?.abilities == [.calendar])
        #expect(state.findAgent("c2")?.abilities == [])
        #expect(fixture.access.biometric.askCount == 1)
        #expect(fixture.model.openRequests.isEmpty)
    }

    @Test func threeAbilitiesTakeOneFaceId() async throws {
        let fixture = PermissionRequestFixture(try AskOnSwitchFixture(.granted))
        defer { fixture.access.temporary.delete() }
        _ = try await fixture.ask("calendar", "photos", "motion")
        let request = try #require(fixture.model.openRequests.first)

        #expect(await fixture.model.accept(request, abilities: request.abilities) == .proven)

        #expect(fixture.access.biometric.askCount == 1)
        #expect(fixture.access.model.state.findAgent("c1")?.abilities == [.calendar, .photos, .motion])
    }

    @Test func aPartTurnedDownIsRefusedWhileTheRestIsOn() async throws {
        let fixture = PermissionRequestFixture(try AskOnSwitchFixture(.granted))
        defer { fixture.access.temporary.delete() }
        _ = try await fixture.ask("calendar", "photos")
        let request = try #require(fixture.model.openRequests.first)

        #expect(await fixture.model.accept(request, abilities: [.calendar]) == .proven)

        #expect(fixture.access.model.state.usableDeviceAbilities == [.calendar])
        #expect(try listStates(try await fixture.ask("calendar", "photos", "contacts")) == ["calendar on", "photos declined", "contacts waiting"])
    }

    @Test func aDeclinedRequestTurnsNothingOnAndRefusesTheNext() async throws {
        let fixture = PermissionRequestFixture(try AskOnSwitchFixture())
        defer { fixture.access.temporary.delete() }
        _ = try await fixture.ask("calendar")
        fixture.model.decline(try #require(fixture.model.openRequests.first))

        let outcome = try await fixture.ask("photos")

        let ownerName = AppCommandRunner.ownerName
        #expect(outcome == .refused(PermissionRequestText.buildDeclined(ownerName: ownerName, turnedDown: [.calendar], notAsked: [.photos])))
        let again = try await fixture.ask("calendar")
        #expect(again == .refused(PermissionRequestText.buildDeclined(ownerName: ownerName, turnedDown: [.calendar], notAsked: [])))
        #expect(fixture.access.model.state.usableDeviceAbilities.isEmpty)
        #expect(fixture.access.totalAsks == 0)
        #expect(fixture.listAudit().first == "owner perms.request C1 declined")
    }

    @Test func aFailedFaceIdLeavesTheRequestWaiting() async throws {
        let fixture = PermissionRequestFixture(try AskOnSwitchFixture(.granted, biometric: .cancelled))
        defer { fixture.access.temporary.delete() }
        _ = try await fixture.ask("calendar")
        let request = try #require(fixture.model.openRequests.first)

        #expect(await fixture.model.accept(request, abilities: [.calendar]) == .notProven(.cancelled))

        #expect(fixture.access.model.state.usableDeviceAbilities.isEmpty)
        #expect(fixture.model.openRequests == [request])
    }

    @Test func anIosRefusalTurnsNothingOnAndSkipsFaceId() async throws {
        let fixture = PermissionRequestFixture(try AskOnSwitchFixture(afterAsk: .denied))
        defer { fixture.access.temporary.delete() }
        _ = try await fixture.ask("calendar")
        let request = try #require(fixture.model.openRequests.first)

        #expect(await fixture.model.accept(request, abilities: [.calendar]) == .refusedByIos)

        #expect(fixture.access.biometric.askCount == 0)
        #expect(fixture.access.model.state.usableDeviceAbilities.isEmpty)
        #expect(fixture.model.openRequests == [request])
    }

    @Test func turningItOnUnderAbilitiesEndsTheRequest() async throws {
        let fixture = PermissionRequestFixture(try AskOnSwitchFixture(.granted))
        defer { fixture.access.temporary.delete() }
        _ = try await fixture.ask("calendar")

        #expect(await fixture.access.model.shareAbility(.calendar, with: AgentChoices(startingAgentId: "c1")) == .proven)
        await fixture.model.refresh()

        #expect(fixture.model.openRequests.isEmpty)
        #expect(fixture.store.find().requests.isEmpty)
    }

    @Test func anAbilityThisDeviceLacksIsRefused() async throws {
        let access = try AskOnSwitchFixture(exceptions: [.health: FakeAccess(.notOnDevice)])
        let fixture = PermissionRequestFixture(access)
        defer { fixture.access.temporary.delete() }

        #expect(try await fixture.ask("health") == .refused(PermissionRequestText.buildNotOnThisPhone(.health)))
        #expect(fixture.model.openRequests.isEmpty)
    }

    @Test func aNoticeNamesTheAgentTheAbilitiesAndItsWords() throws {
        let request = PermissionRequest(
            id: "r1", connectionId: "c1", abilities: [.calendar, .photos], words: try .parse("to plan the week"), askedAtMs: 0
        )

        let notice = PermissionNotice.build(request, agentName: "Claude")

        #expect(notice.title == "Claude")
        #expect(notice.body == "Wants to use \(NameList.build(["Calendar", "Photos"])): “to plan the week”")
    }
}
