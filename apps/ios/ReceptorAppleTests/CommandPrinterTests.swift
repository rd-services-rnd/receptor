import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct CommandPrinterTests {
    private let record = CommandRecord([
        "name": .string("Sam"),
        "phones": .texts(["+61 400", "+61 401"]),
        "skipped": nil,
        "age": .int(3),
    ])

    @Test func plainTextKeepsFieldOrderAndDropsMissingFields() throws {
        let printer = try CommandPrinter.parse(CapabilityFixture.parse("contacts get 1"), files: MemoryOutputFiles())

        #expect(printer.render(record) == "name: Sam\nphones: +61 400,+61 401\nage: 3\n")
    }

    @Test func jsonIsOneLineInFieldOrder() throws {
        let printer = try CommandPrinter.parse(CapabilityFixture.parse("contacts get 1 --json"), files: MemoryOutputFiles())

        #expect(printer.render(record) == "{\"name\":\"Sam\",\"phones\":[\"+61 400\",\"+61 401\"],\"age\":3}\n")
    }

    @Test func fieldsSelectAndFillMissingWithNull() throws {
        let printer = try CommandPrinter.parse(CapabilityFixture.parse("contacts get 1 --json --fields age,nope"), files: MemoryOutputFiles())

        #expect(printer.render(record) == "{\"age\":3,\"nope\":null}\n")
    }

    @Test func listIsATableWithAHeaderAndHonoursTheLimit() throws {
        let printer = try CommandPrinter.parse(CapabilityFixture.parse("contacts search a --limit 1"), files: MemoryOutputFiles())
        let second = CommandRecord(["name": .string("Al\tex"), "note": .string("x")])

        #expect(printer.renderList([record, second]) == "name\tphones\tage\nSam\t+61 400,+61 401\t3\n")
        #expect(printer.renderList([second]) == "name\tnote\nAl ex\tx\n")
    }

    @Test func emptyListPrintsTheEmptyTextUnlessJson() throws {
        let environment = CapabilityFixture.buildEnvironment()
        let text = try CommandPrinter.parse(CapabilityFixture.parse("contacts search a"), files: MemoryOutputFiles())
        let json = try CommandPrinter.parse(CapabilityFixture.parse("contacts search a --json"), files: MemoryOutputFiles())

        #expect(try text.emitList([], empty: "(nothing)", environment: environment) == .ok("(nothing)\n"))
        #expect(try json.emitList([], environment: environment) == .ok(""))
    }

    @Test func outWritesTheListToAFileAndSaysWhere() throws {
        let files = MemoryOutputFiles()
        let printer = try CommandPrinter.parse(CapabilityFixture.parse("contacts search a --json --out found.jsonl"), files: files)

        let outcome = try printer.emitList([record], environment: CapabilityFixture.buildEnvironment(files: files))

        #expect(outcome == .ok("1 items (0 KB) written to out/found.jsonl\n"))
        #expect(files.find("out/found.jsonl").map { String(decoding: $0, as: UTF8.self) } == record.toJsonLine() + "\n")
    }

    @Test func bigListSpillsToAFileWithAPreview() throws {
        let files = MemoryOutputFiles()
        let printer = try CommandPrinter.parse(CapabilityFixture.parse("contacts search a --limit 1000"), files: files)
        let rows = (0..<600).map { CommandRecord(["n": .int(Int64($0)), "pad": .string(String(repeating: "x", count: 40))]) }

        let outcome = try printer.emitList(rows, environment: CapabilityFixture.buildEnvironment(files: files))

        #expect(files.paths == ["out/contacts-search-1765700000.tsv"])
        #expect(outcome.output.hasPrefix("600 items ("))
        #expect(outcome.output.contains("written to out/contacts-search-1765700000.tsv\nFirst lines:\nn\tpad\n0\t"))
    }

    @Test func badLimitIsAUsageError() throws {
        #expect(throws: UsageError.self) {
            try CommandPrinter.parse(CapabilityFixture.parse("contacts search a --limit 0"), files: MemoryOutputFiles())
        }
    }
}
