import Foundation
import Testing
@testable import ReceptorCore

struct SmallParityTests {
    private struct PermsContract: Decodable {
        struct Command: Decodable {
            let name: String
            let outputFieldValues: [String: [String]]?
        }

        let commands: [Command]
    }

    private static func parse(_ line: String) throws -> IosCommandCall {
        try IosCommandCall.parse(argv: line.split(separator: " ").map(String.init))
    }

    @Test(arguments: [
        ("contacts search", ContactSearch.everyone), ("contacts search Kate Lee", .byName("Kate Lee")),
        ("contacts search +61 491 570 006", .byPhone("+61 491 570 006")), ("contacts search kate@example.com", .byEmail("kate@example.com")),
        ("contacts search ()", .byName("()")),
    ])
    func aContactSearchReadsItsTextLikeAndroid(line: String, search: ContactSearch) throws {
        #expect(ContactSearch.parse(try Self.parse(line).positionals) == search)
    }

    @Test(arguments: [
        ("contacts search", nil, 50), ("contacts search", 20_000, 10_000), ("health read steps", nil, 1_000),
        ("health read steps", 5_000, 5_000), ("calendar events", nil, 50), ("calendar events", 5_000, 1_000),
        ("sensor read gyroscope", nil, Int.max),
    ])
    func eachListHasItsOwnLimit(line: String, asked: Int?, limit: Int) throws {
        #expect(try ListLimit.find(Self.parse(line).command).apply(asked) == limit)
    }

    @Test func aLimitStartsAtOne() {
        #expect(throws: UsageError("--limit needs a number from 1")) { try ListLimit.listing.apply(0) }
    }

    @Test func aSensorRateIsOneOfAndroidsFour() throws {
        #expect(try SensorRate.parse(Self.parse("sensor read motion").args) == .normal)
        #expect(try SensorRate.parse(Self.parse("sensor read motion --rate game").args) == .game)
        #expect(SensorRate.normal.intervalMs == 200)
        #expect(throws: UsageError("--rate is normal, ui, game or fastest")) {
            try SensorRate.parse(Self.parse("sensor read motion --rate slow").args)
        }
    }

    @Test func accessUsesOnlyTheSharedWords() throws {
        let document = try JSONDecoder().decode(PermsContract.self, from: Data(contentsOf: IosCommandRegistryTests.commandsJson))
        let perms = try #require(document.commands.first { $0.name == "perms" })
        #expect(perms.outputFieldValues?["access"].map(Set.init) == Set(AbilityAccess.allCases.map(\.key)))
        #expect(AbilityAccess.find(.asked) == .unknown)
        #expect(AbilityAccess.find(.restricted) == .denied)
        #expect(AbilityAccess.find(.writeOnly) == .limited)
        #expect(AbilityAccess.find(.notOnDevice) == nil)
    }

    @Test func aReplyIsCutBetweenLines() {
        let text = "type\n" + String(repeating: "12345\n", count: 10)
        #expect(ReplyFit.build(text, keepingLines: 2, maxBytes: 100) == ReplyFit(text: text, isCut: false))
        #expect(ReplyFit.build(text, keepingLines: 2, maxBytes: 24) == ReplyFit(text: "type\n12345\n12345\n12345\n", isCut: true))
        #expect(ReplyFit.build(text, keepingLines: 2, maxBytes: 3) == ReplyFit(text: "type\n12345\n", isCut: true))
    }

    @Test func theTwoGeneralTopicsReadLikeAndroidsFiles() throws {
        #expect(GuideTopic.allCases.map(\.rawValue) == ["basics", "errors"])
        #expect(try GuideTopic.parse("errors").text.hasPrefix("---\nname: receptor-errors\ndescription: Handle refusals and timeouts.\n---\n\nCheck the exit code."))
        #expect(throws: UsageError("Run receptor skill to see available topics.")) { try GuideTopic.parse("places") }
        for topic in GuideTopic.allCases {
            #expect(!topic.text.contains("Android"))
            #expect(topic.text.hasSuffix("\n"))
        }
        #expect(GuideTopic.buildList().contains("  basics  Run a command and check the result.\n"))
    }

    @Test func manyFilesCanBeHashedInOneCall() throws {
        #expect(try Self.parse("files hash out/a out/b out/c").positionals.count == 3)
        #expect(throws: IosCommandUsageError.invalidArguments(command: .filesHash, message: "missing <file>...")) {
            try Self.parse("files hash")
        }
    }

    @Test func theGuideNamesEveryHealthTypeAnAgentCanRead() {
        let list = HealthGuide.buildReadList()

        #expect(HealthType.allCases.allSatisfy { list.contains($0.key) })
        #expect(list.contains("total_calories (daily only), exercise"))
        #expect(list.contains("heart_rate_variability (SDNN, not RMSSD), vo2_max"))
    }
}
