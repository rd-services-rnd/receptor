import Foundation
import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct RequestShowsEverythingTests {
    private static let hiddenName = "photo\u{202E}gpj.exe"
    private static let shownName = "photo⟨U+202E⟩gpj.exe"

    private func findFact(_ label: String, in request: CommandAsk) -> String? {
        RequestRow.list(request, modeLabel: nil).lazy.compactMap { row in
            if case .fact(label, let value) = row { value } else { nil }
        }.first
    }

    @Test func hiddenCharactersInAFileNameAndAnAgentsNameAreShownAsCodes() async throws {
        let fixture = try RequestFixture(agentName: "Clau\u{200B}de\nReceptor")
        defer { fixture.delete() }
        try fixture.sharing.fixture.write("hello", at: "files/\(Self.hiddenName)")

        let request = try await fixture.askToRun("receptor files share 'files/\(Self.hiddenName)'")

        #expect(request.agentName == "Clau⟨U+200B⟩de⟨U+000A⟩Receptor")
        #expect(request.commandLine == "receptor files share 'files/\(Self.shownName)'")
        #expect(findFact("File", in: request) == Self.shownName)
        #expect(findFact("Folder", in: request) == "files")
    }

    @Test func aViewRequestShowsHiddenCharactersInThePath() async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }
        try fixture.sharing.fixture.write("hello", at: "files/\(Self.hiddenName)")

        let request = try await fixture.askToView("files/\(Self.hiddenName)")

        #expect(request.commandLine == "view files/\(Self.shownName)")
    }

    @Test func aNewEventShowsItsGapsAndIsSavedAsWritten() async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }
        let notes = "Bring forms" + String(repeating: "\n", count: 200) + "Pay\u{2800}now"
        let title = "Den\u{200D}tist"

        let request = try await fixture.askToRun(
            "receptor calendar add --title '\(title)' --start 2026-07-03T09:00 --end 2026-07-03T10:00 --notes '\(notes)'",
            isApproved: true
        )

        let change = try #require(request.change)
        #expect(change.item.hasPrefix("Den⟨U+200D⟩tist, "))
        #expect(change.rows.contains(.fact(label: "Title", value: "Den⟨U+200D⟩tist")))
        #expect(change.rows.contains(.fact(label: "Notes", value: "Bring forms\n⟨U+000A × 200⟩\nPay⟨U+2800⟩now")))
        #expect(fixture.calendar.stored.item?.title == title)
        #expect(fixture.calendar.stored.item?.notes == notes)
    }

    @Test func anEventThatIsAlreadySavedShowsItsHiddenCharacters() async throws {
        let dinner = CalendarProviderTests.dinner
        let event = CalendarEvent(
            id: "E1", calendar: dinner.calendar, title: "Din\u{202E}ner\nNow", timing: dinner.timing,
            location: "Kit\u{2066}chen", notes: "One\nTwo\u{7}", url: nil, repeats: nil, occurrenceMs: nil,
            isDetached: false, guestCount: 0, modifiedMs: nil
        )
        let fixture = try RequestFixture(events: [event])
        defer { fixture.delete() }

        let request = try await fixture.askToRun("receptor calendar delete E1")

        let change = try #require(request.change)
        #expect(change.item.hasPrefix("Din⟨U+202E⟩ner⟨U+000A⟩Now, "))
        #expect(change.rows.contains(.fact(label: "Event", value: "Din⟨U+202E⟩ner⟨U+000A⟩Now")))
        #expect(change.rows.contains(.fact(label: "Location", value: "Kit⟨U+2066⟩chen")))
        #expect(change.rows.contains(.fact(label: "Notes", value: "One\nTwo⟨U+0007⟩")))
    }

    @Test(arguments: [
        "receptor health read steps --since 7d --out out/steps.json",
        "receptor contacts search --fields --why Kate",
        "receptor health write weight --kg 82.4 --id w1",
        "receptor health write weight --from - <<'EOF'\n{\"kg\":82.4,\"id\":\"w1\"}\nEOF",
    ])
    func aRequestShowsTheWholeCommandThatWillRun(line: String) async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }

        #expect(try await fixture.askToRun(line).commandLine == line)
    }

    @Test(arguments: [
        ("receptor health read steps --since 7d --out out/steps.json", "receptor health read steps"),
        ("receptor health write weight --kg 82.4 --id w1", "receptor health write weight"),
        ("receptor health write weight --from - <<'EOF'\n{\"kg\":82.4,\"id\":\"w1\"}\nEOF", "receptor health write weight"),
        ("receptor contacts search 'Ka\u{202E}te'", "receptor contacts search 'Ka\u{202E}te'"),
    ])
    func activityKeepsTheShortLineAsItWasSent(line: String, recorded: String) async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }

        _ = try await fixture.askToRun(line)

        let details = fixture.listAuditDetails()
        #expect(details.contains("Claude: \(recorded)"))
        #expect(details.allSatisfy { !$0.contains("82.4") && !$0.contains("--since") })
    }

    @Test(arguments: [
        ("files/Trip/plan.txt", "plan.txt", "files/Trip"),
        ("files/./Trip//plan.txt", "plan.txt", "files/Trip"),
        ("files/holiday.txt", "payroll.txt", "files/Private"),
        ("files/Album/payroll.txt", "payroll.txt", "files/Private"),
        ("shared/Invoices/2026/may.txt", "may.txt", "shared/Invoices/2026"),
        ("shared/one.txt", "one.txt", "shared"),
        ("out/report.txt", "report.txt", "out"),
    ])
    func aSendShowsTheFileAndFolderThatAreReallyUsed(typed: String, name: String, folder: String) async throws {
        let fixture = try RequestFixture()
        defer { fixture.delete() }
        let files = fixture.sharing.fixture
        for path in ["files/Trip/plan.txt", "files/Private/payroll.txt", "picked/Invoices/2026/may.txt", "picked/one.txt", "out/c1/report.txt"] {
            try files.write("hello", at: path)
        }
        try files.share("picked/Invoices", id: "i1")
        try files.share("picked/one.txt", id: "i2")
        let manager = FileManager.default
        try manager.createSymbolicLink(at: files.getUrl("files/holiday.txt"), withDestinationURL: files.getUrl("files/Private/payroll.txt"))
        try manager.createSymbolicLink(at: files.getUrl("files/Album"), withDestinationURL: files.getUrl("files/Private"))

        let request = try await fixture.askToRun("receptor files share \(typed)")

        #expect(findFact("File", in: request) == name)
        #expect(findFact("Folder", in: request) == folder)
    }

    @Test func aPhotoShowsItsNameAndPhotosAsItsFolder() async throws {
        let picture = try TemporaryFolder()
        defer { picture.delete() }
        let url = picture.root.appending(path: "IMG_0001.HEIC")
        try Data("photo".utf8).write(to: url)
        let fixture = try RequestFixture(photo: .ready(url))
        defer { fixture.delete() }

        let request = try await fixture.askToRun("receptor files share photos/p1")

        #expect(findFact("File", in: request) == "IMG_0001.HEIC")
        #expect(findFact("Folder", in: request) == "Photos")
    }
}
