import Testing
@testable import Receptor

struct SigningTeamTests {
    @Test func thePaidTeamKeepsTheShippedGroupAndPush() {
        #expect(SigningTeam.paid.appGroup == "group.app.receptor.ios")
        #expect(SigningTeam.paid.canReceivePush)
    }

    @Test func aPersonalTeamUsesItsOwnGroupAndSkipsPush() {
        #expect(SigningTeam.personal.appGroup == "group.app.receptor.ios.dev")
        #expect(!SigningTeam.personal.canReceivePush)
    }

    @Test func testBuildsAreSignedForThePaidTeam() {
        #expect(SigningTeam.current == .paid)
        #expect(StorageNames.appGroup == SigningTeam.paid.appGroup)
    }
}
