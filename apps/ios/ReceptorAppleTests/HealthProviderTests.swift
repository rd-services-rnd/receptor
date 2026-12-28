import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct HealthProviderTests {
    private static let weight = HealthRecord(
        startMs: CapabilityFixture.nowMs - 60_000,
        endMs: CapabilityFixture.nowMs - 60_000,
        source: "com.example.scales",
        body: .amount(.weight, 82.4)
    )

    private func run(_ line: String, source: HealthFake, files: MemoryOutputFiles = MemoryOutputFiles()) async throws -> CommandOutcome {
        let provider = HealthProvider(source: source, environment: CapabilityFixture.buildEnvironment(files: files))
        return try await CapabilityFixture.run(provider, line)
    }

    @Test func aRecordShowsItsValueUnitAndSource() async throws {
        let outcome = try await run("health read weight --json", source: HealthFake(records: [Self.weight]))

        #expect(outcome.exitCode == .ok)
        #expect(outcome.output.contains(#""weight":"82.4 kg","source":"com.example.scales""#))
    }

    @Test(arguments: ["health read steps", "health daily steps", "health read steps --json", "health daily steps --json"])
    func aLockedPhoneIsARefusalAndNeverAnEmptyResult(line: String) async throws {
        let outcome = try await run(line, source: HealthFake(failure: .locked))

        #expect(outcome.exitCode != .ok)
        #expect(outcome.output.hasPrefix("receptor: locked: The phone is locked"))
        #expect(outcome.output.contains("Try again once the phone is unlocked."))
    }

    @Test(arguments: ["health read steps", "health read steps --json"])
    func anEmptyResultNeverClaimsThereWasNoActivity(line: String) async throws {
        let outcome = try await run(line, source: HealthFake())

        #expect(outcome.exitCode == .ok)
        #expect(outcome.output.contains("Nothing for steps was shared with Receptor or recorded since"))
        #expect(outcome.output.contains("don't read this as no activity"))
        #expect(outcome.output.hasPrefix(#"{"records":0"#) == line.hasSuffix("--json"))
    }

    @Test func beforeIosHasAskedTheAnswerIsToOpenReceptor() async throws {
        let outcome = try await run("health read steps", source: HealthFake(access: .notAsked))

        #expect(outcome.output.hasPrefix("receptor: unavailable:"))
        #expect(outcome.output.contains("needs to open Receptor on the phone"))
    }

    @Test func aDeviceWithoutAppleHealthSaysSo() async throws {
        let outcome = try await run("health types", source: HealthFake(access: .notOnDevice))

        #expect(outcome.output.hasPrefix("receptor: unavailable: This device has no Apple Health."))
    }

    @Test(arguments: ["health read weight", "health read weight --json"])
    func aLongAnswerIsCutToFitAndSaysSo(line: String) async throws {
        let source = HealthFake(records: Array(repeating: Self.weight, count: 900))

        let shown = try await run(line, source: source)
        let files = MemoryOutputFiles()
        let saved = try await run(line + " --out all", source: source, files: files)

        #expect(shown.output.utf8.count < 17 * 1024)
        #expect(shown.output.contains("There are more records. Use --out for all of them or move --since later."))
        #expect(shown.output.hasSuffix("\n"))
        #expect(saved.output.hasPrefix("900 records written"))
        let file = String(decoding: try #require(files.paths.first.flatMap(files.find)), as: UTF8.self)
        #expect(!file.contains("There are more records"))
    }

    @Test func aFileGoesToTheHealthFolderWithANameReceptorChooses() async throws {
        let files = MemoryOutputFiles()
        let outcome = try await run("health read weight --out ../../files/weight.tsv", source: HealthFake(records: [Self.weight]), files: files)

        let path = try #require(files.paths.first)
        #expect(files.paths.count == 1)
        #expect(path.hasPrefix("out/health/health-read-"))
        #expect(outcome.output == "1 record written to \(path). Receptor deletes it the next time it runs after a day.\n")
        #expect(!outcome.output.contains("82.4"))
    }
}
