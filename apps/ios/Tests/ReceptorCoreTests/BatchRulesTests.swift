import Foundation
import Testing
@testable import ReceptorCore

struct BatchRulesTests {
    private func buildAsked(_ command: IosCommand, _ kind: ChangeKind? = nil, count: Int = 1) -> AskedCommand {
        AskedCommand(command: command, change: kind.map { ChangePreview(kind: $0, item: "", rows: [], count: count) })
    }

    @Test func twentyStepsMayAsk() {
        #expect(BatchRules.findTooMany(asking: 20) == nil)
        #expect(BatchRules.findTooMany(asking: 21) == Reasons.fail(
            .unavailable,
            "A batch can ask about at most 20 steps; this one has 21.",
            hint: "Split it into smaller batches."
        ))
    }

    @Test func twoStepsThatChangeOneItemAreRefusedAndNamed() {
        let event = ChangedItem(noun: "event", id: "E1")
        let failure = BatchRules.findSameItem([(1, [event]), (3, [ChangedItem(noun: "event", id: "E2")]), (4, [event])])
        #expect(failure == Reasons.fail(
            .failed,
            "Steps 1 and 4 change the same event. Nothing in the batch ran.",
            hint: "Send them separately."
        ))
    }

    @Test func anAddAndDifferentKindsOfItemWithOneIdMayShareABatch() {
        #expect(BatchRules.findSameItem([
            (1, []), (2, []), (3, [ChangedItem(noun: "event", id: "1")]), (4, [ChangedItem(noun: "reminder", id: "1")]),
        ]) == nil)
    }

    @Test func aChangeNamesTheItemItChangesAndAnAddNamesNone() throws {
        let time = ChangeFixtures.time
        let contacts = ContactChanges(store: FakeContactStore(ChangeFixtures.contact()))
        let events = EventChanges(store: FakeEventStore(ChangeFixtures.event()), time: time)
        let series = EventChanges(
            store: FakeEventStore(ChangeFixtures.event(repeats: ChangeFixtures.weekly, occurrenceMs: ChangeFixtures.dentistTiming.startMs)),
            time: time
        )
        let reminders = ReminderChanges(store: FakeReminderStore(ChangeFixtures.reminder()), time: time)
        let event = ChangedItem(noun: "event", id: "e1")
        let reminder = ChangedItem(noun: "reminder", id: "r1")

        #expect(try contacts.prepare(ChangeFixtures.call("contacts", "add", "--given", "Sam")).items.isEmpty)
        #expect(try contacts.prepare(ChangeFixtures.call("contacts", "edit", "c1", "--given", "Kim")).items
            == [ChangedItem(noun: "contact", id: "c1")])
        #expect(try events.prepare(ChangeFixtures.call(
            "calendar", "add", "--title", "A", "--start", "2026-07-03T09:00", "--end", "2026-07-03T10:00"
        )).items.isEmpty)
        #expect(try events.prepare(ChangeFixtures.call("calendar", "edit", "e1", "--title", "A")).items == [event])
        #expect(try events.prepare(ChangeFixtures.call("calendar", "delete", "e1")).items == [event])
        #expect(try series.prepare(ChangeFixtures.call("calendar", "delete", "e1", "--series")).items == [event])
        #expect(try series.prepare(ChangeFixtures.call("calendar", "delete", "e1", "--occurrence", "2026-07-03T09:00")).items == [event])
        #expect(try reminders.prepare(ChangeFixtures.call("reminders", "add", "--title", "A")).items.isEmpty)
        #expect(try reminders.prepare(ChangeFixtures.call("reminders", "edit", "r1", "--title", "A")).items == [reminder])
        #expect(try reminders.prepare(ChangeFixtures.call("reminders", "complete", "r1")).items == [reminder])
        #expect(try reminders.prepare(ChangeFixtures.call("reminders", "delete", "r1")).items == [reminder])
    }

    @Test(arguments: [
        ([(IosCommand.calendarAdd, ChangeKind.add, 1)], "add an event", 1),
        ([(.calendarAdd, .add, 1), (.calendarAdd, .add, 1), (.calendarAdd, .add, 1)], "add 3 events", 3),
        ([(.remindersComplete, .edit, 1), (.remindersComplete, .edit, 1)], "complete 2 reminders", 2),
        ([(.contactsEdit, .edit, 1), (.contactsEdit, .edit, 1)], "edit 2 contacts", 2),
        ([(.contactsDelete, .delete, 1), (.contactsDelete, .delete, 1)], "delete 2 contacts", 2),
        ([(.calendarAdd, .add, 1), (.calendarDelete, .delete, 1)], "do 2 things", 2),
        ([(.remindersEdit, .edit, 1), (.remindersComplete, .edit, 1)], "do 2 things", 2),
        ([(.healthWrite, .add, 3), (.healthWrite, .add, 1)], "add 4 Apple Health entries", 4),
        ([(.healthWrite, .edit, 1), (.healthWrite, .edit, 1)], "change 2 Apple Health entries", 2),
        ([(.healthWrite, .add, 3), (.healthWrite, .edit, 1)], "do 2 things", 2),
        ([(.healthDelete, .delete, 20)], "delete 20 Apple Health entries", 20),
    ] as [([(IosCommand, ChangeKind, Int)], String, Int)])
    func aBatchNamesItsKindOrCountsItsThings(steps: [(IosCommand, ChangeKind, Int)], attempt: String, count: Int) {
        let asked = steps.map { buildAsked($0.0, $0.1, count: $0.2) }
        #expect(BatchText.buildAttempt(asked) == attempt)
        #expect(BatchText.countThings(asked) == count)
    }

    @Test(arguments: [
        ([IosCommand.filesShare, .filesShare], "send 2 files"),
        ([.notifPost, .notifPost], "post 2 notifications"),
        ([.contactsSearch, .contactsSearch], "do 2 things"),
        ([.filesShare, .shortcutsRun], "do 2 things"),
    ])
    func stepsWithoutAChangeAreNamedToo(commands: [IosCommand], attempt: String) {
        #expect(BatchText.buildAttempt(commands.map { buildAsked($0) }) == attempt)
    }

    @Test(arguments: [
        (IosCommand.calendarAdd, ChangeKind.add, 1, "Add an event"),
        (.healthWrite, .add, 3, "Add 3 Apple Health entries"),
        (.remindersComplete, .edit, 1, "Complete a reminder"),
    ])
    func aStepIsHeadedByWhatItDoes(command: IosCommand, kind: ChangeKind, count: Int, title: String) {
        #expect(CommandText.buildTitle(buildAsked(command, kind, count: count)) == title)
    }

    @Test func activityFindsABatchFromItsRecordedLine() {
        let line = BatchText.buildAuditLine(["receptor calendar delete E1", "receptor health write weight"])
        #expect(line == "receptor batch\nreceptor calendar delete E1\nreceptor health write weight")
        #expect(CommandText.findCommand(line: line) == .batch)
    }

    @Test func aBatchIsRecordedWithoutItsSteps() throws {
        let sent = "receptor batch <<'EOF'\nhealth write weight --kg 82.4 --id w1\nEOF"
        let call = try IosCommandCall.parse(argv: ["batch"], stdin: "health write weight --kg 82.4 --id w1\n")
        #expect(CallAudit.buildDetail(call, line: sent) == "receptor batch")
    }

    @Test func anApprovedBatchHasTimeLeftToRun() throws {
        #expect(try IosCommandCall.parse(argv: ["batch"]).msNeededAfterApproval == 5_000)
    }

    @Test func helpShowsHowToSendSteps() {
        let help = IosCommandHelp.build(.batch)
        #expect(help.hasPrefix("""
        receptor batch [options]

        Run several commands as one job, with one request (asks)

        Reads the steps from stdin, one receptor command per line (without the word receptor):
          receptor batch --why "You asked me to add both" <<'EOF'
        """))
        #expect(help.contains("\n  EOF\nReceptor reads the whole list first."))
        #expect(help.contains("At most 50 steps, 20 that ask.\n"))
        #expect(help.contains("\n\nOptions:\n  --keep-going          carry on after a step fails\n  --why TEXT "))
    }

    @Test func theStepsInTheHelpCanBeSentAsTheyAre() throws {
        let lines = BatchText.details.split(separator: "\n").map(String.init)
        let start = try #require(lines.firstIndex { $0.hasSuffix("<<'EOF'") })
        let end = try #require(lines.firstIndex { $0 == "  EOF" })
        #expect(try BatchStep.parseAll(lines[(start + 1)..<end].joined(separator: "\n")).count == 2)
    }

    @Test func aStepThatReadsOthersWordsMarksTheAgent() {
        let sessions = AgentSessions(instanceId: "instance")
        let marks = ReadMarks(sessions: sessions, clock: SystemClock())
        marks.markStep(.status, connectionId: "c")
        #expect(sessions.countLocalReads(connectionId: "c") == 0)
        marks.markStep(.calendarEvents, connectionId: "c")
        #expect(sessions.countLocalReads(connectionId: "c") == 1)
    }
}
