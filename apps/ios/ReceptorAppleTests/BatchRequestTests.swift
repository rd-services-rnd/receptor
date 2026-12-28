import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

@MainActor
struct BatchRequestTests {
    private static let add = "calendar add --title Dentist --start 2026-07-03T09:00 --end 2026-07-03T10:00"
    private static let weigh = "health write weight --kg 82.4 --id w1"
    private static let delete = "calendar delete E1"

    private func buildLine(_ steps: [String], options: String = "") -> String {
        "receptor batch\(options) <<'EOF'\n\(steps.joined(separator: "\n"))\nEOF"
    }

    private func getOutput(_ reply: ToolResult) throws -> String {
        try #require(reply.structured?.objectValue?["output"]?.stringValue)
    }

    @Test func oneRequestShowsEachStepThatAsksAndTheWholeCommand() async throws {
        let fixture = try RequestFixture(mode: .careful, events: [CalendarProviderTests.dinner])
        defer { fixture.delete() }
        let line = buildLine(["health types", Self.weigh, Self.delete], options: " --why 'You asked'")

        let request = try await fixture.askToRun(line)

        #expect(request.title == "Claude wants to do 2 things")
        #expect(request.approveVerb == "Approve all 2")
        #expect(request.steps.map(\.title) == ["Add an Apple Health entry", "Delete an event"])
        #expect(request.steps[0].change?.rows.first == .fact(label: "Weight", value: "82.4 kg"))
        #expect(request.steps[1].change?.rows.contains(.fact(label: "Event", value: "Dinner")) == true)
        #expect(request.commandLine == line)
        #expect(request.reason == "You asked")
        #expect(request.abilities == [.calendar, .health])
    }

    @Test func aStepKeepsItsNumberInTheWholeListWhenStepsBetweenDontAsk() async throws {
        let fixture = try RequestFixture(mode: .careful, events: [CalendarProviderTests.dinner])
        defer { fixture.delete() }

        let (asked, reply) = try await fixture.run(buildLine(["health types", Self.weigh, "health types", Self.delete])) { true }

        let request = try #require(asked)
        #expect(request.steps.map(request.findHeading) == ["2. Add an Apple Health entry", "4. Delete an event"])
        let output = try getOutput(reply)
        #expect(output.contains("\n2 ok       {\"written\""))
        #expect(output.contains("\n4 ok       {\"id\":\"E1\""))
    }

    @Test func aStepThatCannotBeUndoneOrLeavesThePhoneMarksItselfAndTheWholeRequest() async throws {
        let fixture = try RequestFixture(mode: .careful, events: [CalendarProviderTests.dinner])
        defer { fixture.delete() }
        try fixture.sharing.fixture.write("hello", at: "files/a.txt")

        let request = try await fixture.askToRun(buildLine([Self.weigh, Self.delete, "files share files/a.txt"]))

        #expect(RequestMarks.listTexts(request, deviceNoun: "iPhone") == ["Leaves this iPhone", "Can’t be undone"])
        #expect(request.steps.map { RequestMarks.listTexts($0, deviceNoun: "iPhone") } == [[], ["Can’t be undone"], ["Leaves this iPhone"]])
        #expect(RequestNotice.build(request, deviceNoun: "iPhone").body
            == "Wants to do 3 things. This leaves the iPhone. Answer within a minute.")
    }

    @Test func stepsOfOneKindAreNamedAndCounted() async throws {
        let fixture = try RequestFixture(mode: .careful)
        defer { fixture.delete() }

        let request = try await fixture.askToRun(buildLine([Self.add, Self.add, Self.add]))

        #expect(request.title == "Claude wants to add 3 events")
        #expect(request.approveVerb == "Approve all 3")
    }

    @Test func aBatchWithOneStepThatAsksReadsLikeThatStepAlone() async throws {
        let fixture = try RequestFixture(mode: .careful)
        defer { fixture.delete() }

        let request = try await fixture.askToRun(buildLine(["health types", Self.add]))

        #expect(request.title == "Claude wants to add an event")
        #expect(request.approveVerb == "Approve")
        #expect(request.onlyItem == request.steps.first?.change?.item)
        #expect(request.steps.map(request.findHeading) == [nil])
    }

    @Test func aStepShowsItsOwnCommandOnlyWhenItHasNoDetails() async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }
        try fixture.sharing.fixture.write("hello", at: "files/a.txt")

        let request = try await fixture.askToRun(buildLine(["contacts search Kate", Self.add, "files share files/a.txt"]))

        #expect(RequestRow.list(request.steps[0]) == [.command("receptor contacts search Kate")])
        #expect(RequestRow.list(request.steps[1]).isEmpty)
        #expect(RequestRow.list(request.steps[2]).first == .fact(label: "File", value: "a.txt"))
    }

    @Test func hiddenCharactersInAStepAreShownAsCodes() async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }

        let request = try await fixture.askToRun(buildLine(["contacts search 'Ka\u{202E}te'", "contacts search Sam"]))

        #expect(request.steps[0].line == "receptor contacts search 'Ka⟨U+202E⟩te'")
        #expect(request.commandLine.contains("Ka⟨U+202E⟩te"))
    }

    @Test func anApprovedBatchRunsInOrderAndRecordsEachStepWithoutHealthValues() async throws {
        let fixture = try RequestFixture(mode: .careful)
        defer { fixture.delete() }

        let (_, reply) = try await fixture.run(buildLine([Self.weigh, Self.add])) { true }

        #expect(!reply.isError)
        let output = try getOutput(reply)
        #expect(output.hasPrefix("1 ok       {\"written\":\"weight\",\"id\":\"w1\"}\n2 ok       calendar add"))
        #expect(fixture.health.saveCount == 1)
        #expect(fixture.calendar.stored.writeCount == 1)
        let entries = fixture.sharing.fixture.audit.recent(limit: 100)
        #expect(entries.map(\.action).filter { $0 != "confirm" }.sorted() == ["calendar.add", "health.write"])
        #expect(entries.allSatisfy { !$0.detail.contains("82.4") })
        #expect(entries.contains { $0.action == "confirm" && $0.detail.hasPrefix("Claude: receptor batch\n") })
    }

    @Test func aDeclinedBatchDoesNothingAndIsRecordedOnce() async throws {
        let fixture = try RequestFixture(mode: .careful, events: [CalendarProviderTests.dinner])
        defer { fixture.delete() }

        let (_, reply) = try await fixture.run(buildLine([Self.weigh, Self.delete])) { false }

        #expect(try getOutput(reply).hasPrefix("receptor: declined: the owner said no on the phone. Nothing in the batch ran."))
        #expect(fixture.health.saveCount == 0)
        #expect(fixture.calendar.stored.writeCount == 0)
        #expect(fixture.sharing.fixture.audit.recent(limit: 100).filter { $0.action != "confirm" }.count == 1)
    }

    @Test func aStepThatIsRefusedStopsTheBatchBeforeAnyoneIsAsked() async throws {
        let fixture = try RequestFixture(mode: .readOnly)
        defer { fixture.delete() }

        let (request, reply) = try await fixture.run(buildLine(["contacts search Kate", Self.add])) { true }

        #expect(request == nil)
        #expect(try getOutput(reply).contains("step 2"))
        #expect(fixture.calendar.stored.writeCount == 0)
        #expect(fixture.sessions.countLocalReads(connectionId: "c1") == 0)
    }

    @Test func twoStepsOnOneItemAreRefusedWithoutAsking() async throws {
        let fixture = try RequestFixture(mode: .careful, events: [CalendarProviderTests.dinner])
        defer { fixture.delete() }

        let (request, reply) = try await fixture.run(buildLine(["calendar edit E1 --title Lunch", Self.weigh, Self.delete])) { true }

        #expect(request == nil)
        let output = try getOutput(reply)
        #expect(output.contains("Steps 1 and 3 change the same event. Nothing in the batch ran."))
        #expect(output.contains("Send them separately."))
        #expect(fixture.calendar.stored.writeCount == 0)
        #expect(fixture.health.saveCount == 0)
    }

    @Test func aReadInsideABatchCountsAsARead() async throws {
        let fixture = try RequestFixture(mode: .careful)
        defer { fixture.delete() }

        let (request, reply) = try await fixture.run(buildLine(["contacts search Kate"])) { true }

        #expect(request == nil)
        #expect(!reply.isError)
        #expect(fixture.sessions.countLocalReads(connectionId: "c1") == 1)
    }

    @Test func aPhotoAsksOnItsOwnWhenItsTurnComes() async throws {
        let fixture = try RequestFixture(mode: .careful)
        defer { fixture.delete() }

        let request = try await fixture.askToRun(buildLine(["contacts search Kate", "cam photo"]))

        #expect(request.command == .camPhoto)
        #expect(request.steps.isEmpty)
        #expect(request.subject == .photo(.back))
    }
}
