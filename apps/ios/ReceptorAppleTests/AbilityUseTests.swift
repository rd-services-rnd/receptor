import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct AbilityUseTests {
    private nonisolated static let add = "receptor calendar add --title Dentist --start 2026-07-03T09:00 --end 2026-07-03T10:00"
    private nonisolated static let share = "receptor files share files/plan.txt"

    @Test(arguments: [(add, IosAbility.calendar), (share, .files)])
    func anAbilityCountsAsUsedOnlyOnceTheOwnerApproves(line: String, ability: IosAbility) async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }
        try fixture.sharing.fixture.write("plan", at: "files/plan.txt")

        _ = try await fixture.run(line) {
            #expect(fixture.uses.all.isEmpty)
            return false
        }
        #expect(fixture.uses.all.isEmpty)

        _ = try await fixture.run(line) { true }
        #expect(Set(fixture.uses.all) == [ability])
    }

    @Test func aViewedFileCountsAsFilesOnceApproved() async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }
        try fixture.sharing.fixture.write("plan", at: "files/plan.txt")

        _ = try await fixture.view("files/plan.txt") { false }
        #expect(fixture.uses.all.isEmpty)
        _ = try await fixture.view("files/plan.txt") { true }
        #expect(fixture.uses.all == [.files])
    }
}
