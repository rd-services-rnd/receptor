import Testing
@testable import ReceptorCore

struct BatchStepTests {
    private func parse(_ lines: String...) throws -> [BatchStep] {
        try BatchStep.parseAll(lines.joined(separator: "\n"))
    }

    private func expectUsage(_ message: String, _ stdin: String?, sourceLocation: SourceLocation = #_sourceLocation) {
        #expect(throws: UsageError(message), sourceLocation: sourceLocation) { try BatchStep.parseAll(stdin) }
    }

    @Test(arguments: [nil, "", "\n # comment\n \t"])
    func aBatchWithNoStepsIsRefused(stdin: String?) {
        expectUsage("no steps: give one receptor command per line on stdin", stdin)
    }

    @Test func fiftyStepsAreTheMost() throws {
        #expect(try BatchStep.parseAll(Array(repeating: "status", count: 50).joined(separator: "\n")).count == 50)
        expectUsage("at most 50 steps in one batch (this has 51)", Array(repeating: "status", count: 51).joined(separator: "\n"))
    }

    @Test func commentsAndTheWordReceptorAreLeftOut() throws {
        let steps = try parse("# comment", "", " receptor contacts search 'two words'\r", " status", "contacts search #literal")
        #expect(steps.map(\.line) == ["contacts search 'two words'", "status", "contacts search '#literal'"])
        #expect(steps.map(\.number) == [1, 2, 3])
    }

    @Test func aLineSeparatorInsideAValueStartsNoNewStep() throws {
        let steps = try parse("contacts search 'Sam\u{2028}status'")
        #expect(steps.map(\.call.positionals) == [["Sam\u{2028}status"]])
    }

    @Test(arguments: [
        ("contacts search 'open", "step 2: a ' quote isn't closed"),
        ("contacts search \"open", "step 2: a \" quote isn't closed"),
        ("contacts search Sam | head", "step 2: '|' isn't allowed: steps are receptor arguments, not shell"),
        ("status > out/a.txt", "step 2: '>' isn't allowed: steps are receptor arguments, not shell"),
        ("batch", "step 2: a batch can't contain another batch"),
        ("receptor batch", "step 2: a batch can't contain another batch"),
        ("receptor", "step 2: unknown command ''"),
        ("sms send Sam", "step 2: unknown command 'sms send'"),
        ("contacts", "step 2: unknown command 'contacts'"),
        ("contacts drop A1", "step 2: unknown command 'contacts drop'"),
        ("contacts get", "step 2: missing <id>"),
        ("status --loud", "step 2: unknown option --loud"),
    ])
    func aStepThatCantBeReadIsNamed(line: String, message: String) {
        expectUsage(message, "status\n\(line)")
    }

    @Test func theFirstStepThatIsWrongIsTheOneNamed() {
        expectUsage("step 1: unknown command 'nope'", "nope\ncontacts search 'open\nbatch")
    }

    @Test func aShortcutRunsOnlyAsTheLastStep() throws {
        #expect(try parse("status", "shortcuts run Lights").count == 2)
        #expect(try parse("shortcuts run --help", "status").count == 2)
        let message = "step 1: shortcuts run can only be the last step, because it leaves Receptor"
        expectUsage(message, "shortcuts run Lights\nstatus")
        expectUsage(message, "shortcuts run Lights\nshortcuts run Heat")
    }

    @Test(arguments: [
        ("a  'b c' \"d e\"", ["a", "b c", "d e"]),
        ("--title 'It'\\''s'", ["--title", "It's"]),
        ("\"say \\\"hi\\\"\" a\\ b", ["say \"hi\"", "a b"]),
        ("'' x", ["", "x"]),
        ("$HOME a;b a|b", ["$HOME", "a;b", "a|b"]),
        ("end\\", ["end\\"]),
    ])
    func wordsAreReadAsAndroidReadsThem(line: String, words: [String]) throws {
        #expect(try BatchWords.parse(line) == words)
    }

    @Test(arguments: [
        ("calendar delete E1 --why 'You asked'", "calendar delete E1"),
        ("calendar delete --why=You E1 --series", "calendar delete E1 --series"),
        ("calendar add --title=\"It's on\" --start 2026-07-03T09:00", "calendar add '--title=It'\\''s on' --start 2026-07-03T09:00"),
        ("contacts search -- --why", "contacts search -- --why"),
        ("contacts search ''", "contacts search ''"),
    ])
    func aLineIsWrittenOutWithoutItsReason(line: String, shown: String) throws {
        #expect(try parse(line).map(\.line) == [shown])
    }

    @Test func aRefusedStepIsNamedAndKeepsItsReasonAndHint() throws {
        let step = try parse("status", "contacts search Sam")[1]
        let failure = step.buildFailure(Reasons.fail(.abilityOff, "No.", hint: "Ask."))
        #expect(failure == Reasons.fail(.abilityOff, "step 2 (contacts search): No.", hint: "Ask."))
        #expect(step.buildOutcome(.usage(.contactsSearch, message: "missing --title")).output
            == "receptor batch: step 2 (contacts search): missing --title\nRun 'receptor batch --help'.\n")
    }
}
