import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

@Suite("IosCommandCall parsing") struct IosCommandCallTests {
    @Test("A two-word command with a positional and options parses into a typed call")
    func contactsSearch() throws {
        let call = try IosCommandCall.parse(argv: ["contacts", "search", "Sam Lee", "--limit", "5", "--json"])
        #expect(call.command == .contactsSearch)
        #expect(call.positionals == ["Sam Lee"])
        #expect(try call.args.findInt("limit") == 5)
        #expect(call.isJson)
        #expect(!call.isHelpWanted)
    }

    @Test func photoSubjectsAndSearchFilters() throws {
        let subjects = try IosCommandCall.parse(argv: ["photos", "subjects"])
        #expect(subjects.command == .photosSubjects)
        let search = try IosCommandCall.parse(argv: ["photos", "search", "--subject", "cat", "--text", "sale", "--sheet", "out/s.jpg"])
        #expect(search.command == .photosSearch)
        #expect(search.args.findOpt("subject") == "cat")
        #expect(search.args.findOpt("text") == "sale")
        #expect(search.args.findOpt("sheet") == "out/s.jpg")
    }

    @Test func photoSheetRequiresTwoIdsAndAcceptsAnOutputPath() throws {
        let sheet = try IosCommandCall.parse(argv: ["photos", "sheet", "p0", "p1", "--out", "out/s.jpg"])
        #expect(sheet.command == .photosSheet)
        #expect(sheet.positionals == ["p0", "p1"])
        #expect(sheet.args.findOpt("out") == "out/s.jpg")
        #expect(IosCommand.photosSheet.usage == "<id> <id>...")
        #expect(throws: IosCommandUsageError.invalidArguments(command: .photosSheet, message: "missing <id>...")) {
            try IosCommandCall.parse(argv: ["photos", "sheet", "p0"])
        }
    }

    @Test("A one-word command parses with its own flags")
    func status() throws {
        let call = try IosCommandCall.parse(argv: ["status", "--all"])
        #expect(call.command == .status)
        #expect(call.args.hasFlag("all"))
    }

    @Test("Inline option values and values after -- are kept")
    func inlineAndDashDash() throws {
        let call = try IosCommandCall.parse(argv: ["shortcuts", "run", "--input=hello", "--", "--odd name"])
        #expect(call.args.findOpt("input") == "hello")
        #expect(call.positionals == ["--odd name"])
    }

    @Test("--help skips the argument count so help always shows", arguments: [["files", "read", "--help"], ["files", "read", "-h"]])
    func help(argv: [String]) throws {
        let call = try IosCommandCall.parse(argv: argv)
        #expect(call.isHelpWanted)
        #expect(call.command == .filesRead)
    }

    @Test("Usage errors are typed and worded like the Android CLI", arguments: [
        ([String](), IosCommandUsageError.noCommand),
        (["sms", "send"], .unknownCommand("sms")),
        (["contacts", "merge"], .unknownSubcommand(group: "contacts", word: "merge")),
        (["contacts", "delete"], .invalidArguments(command: .contactsDelete, message: "missing <id>")),
        (["contacts", "get"], .invalidArguments(command: .contactsGet, message: "missing <id>")),
        (["contacts", "get", "a", "b"], .invalidArguments(command: .contactsGet, message: "takes at most 1 argument")),
        (["status", "now"], .invalidArguments(command: .status, message: "takes no arguments")),
        (["status", "--colour"], .invalidArguments(command: .status, message: "unknown option --colour")),
        (["loc", "fix", "--timeout"], .invalidArguments(command: .locFix, message: "--timeout needs a value (SECONDS)")),
        (["loc", "last", "-v"], .invalidArguments(command: .locLast, message: "unknown option -v (use --long-form options)")),
        (["skill", "--why", "x"], .invalidArguments(command: .skill, message: "unknown option --why")),
    ])
    func usageErrors(argv: [String], expected: IosCommandUsageError) {
        #expect(throws: expected) {
            try IosCommandCall.parse(argv: argv)
        }
    }

    @Test("Usage error text matches the Android CLI and exits with the usage code")
    func usageText() {
        let invalid = IosCommandUsageError.invalidArguments(command: .contactsGet, message: "missing <id>")
        #expect(invalid.message == "receptor contacts get: missing <id>\nRun 'receptor contacts get --help'.\n")
        #expect(invalid.exitCode == .usage)
        #expect(IosCommandUsageError.unknownCommand("sms").message == "receptor: unknown command 'sms'. Run 'receptor help'.\n")
        #expect(IosCommandUsageError.unknownSubcommand(group: "audit", word: "wipe").message
            == "receptor: unknown command 'audit wipe'\n\n" + IosCommandHelp.buildGroupHelp("audit"))
    }

    @Test("The parser reads argv as ReceptorCommandLine splits it")
    func fromCommandLine() throws {
        guard case .accepted(let argv, _) = ReceptorCommandLine.parse("receptor calendar events --from 2026-12-14 --to 'next week'") else {
            Issue.record("Expected the line to be accepted")
            return
        }
        let call = try IosCommandCall.parse(argv: argv)
        #expect(call.command == .calendarEvents)
        #expect(call.args.findOpt("from") == "2026-12-14")
        #expect(call.args.findOpt("to") == "next week")
    }

    @Test(arguments: IosCommand.groups)
    func aGroupNameAloneOrWithAHelpOptionGivesItsHelp(group: String) {
        let isCommand = IosCommand.allCases.contains { $0.name == group }
        let expected = isCommand ? nil : IosCommandHelp.buildGroupHelp(group)
        for argv in [[group], [group, "--help"], [group, "-h"]] {
            #expect(IosCommandHelp.findOverview(argv: argv, deviceNoun: "phone") == expected)
        }
        #expect(IosCommandHelp.findOverview(argv: [group, "wipe"], deviceNoun: "phone") == nil)
    }

    @Test func aGroupNameIsNotACommandABatchCanRun() {
        for step in ["photos", "photos --help", "photos -h"] {
            #expect(throws: UsageError("step 1: unknown command '\(step)'")) {
                try BatchStep.parseAll(step)
            }
        }
    }

    @Test func helpWordsGiveTheOverviewOrAGroup() {
        let overview = IosCommandHelp.findOverview(argv: ["help"], deviceNoun: "phone")
        #expect(overview?.hasPrefix("receptor: what this phone can do\n") == true)
        #expect(overview?.contains("contacts search") == true)
        #expect(IosCommandHelp.findOverview(argv: ["--help"], deviceNoun: "phone") == overview)
        #expect(IosCommandHelp.findOverview(argv: ["help", "contacts"], deviceNoun: "phone") == IosCommandHelp.buildGroupHelp("contacts"))
        #expect(IosCommandHelp.findOverview(argv: ["contacts", "search", "--help"], deviceNoun: "phone") == nil)
    }
}
