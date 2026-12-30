import Foundation
import ReceptorCore
import ReceptorProtocol
@testable import Receptor

@MainActor
struct PretendAnswers {
    enum Shown: String {
        case some
        case none
        case more
        case pastSheet = "past_sheet"
        case fewDays = "few_days"
    }

    struct Field {
        let key: String
        let json: String

        static func text(_ key: String, _ value: String) -> Field {
            Field(key: key, json: CommandRecord.encode(.string(value)))
        }

        static func list(_ key: String, _ items: [String]) -> Field {
            Field(key: key, json: "[" + items.joined(separator: ",") + "]")
        }
    }

    nonisolated static let pictureBytes = 412_385

    let setup: PretendSetup
    private(set) var lines: [String] = []

    init(_ setup: PretendSetup) {
        self.setup = setup
    }

    mutating func addText(_ command: String, args: [String] = [], given: [String] = [], flags: [String: Bool] = [:]) async throws {
        let words = command.split(separator: " ").map(String.init) + args + given
        let asText = try await PretendPhone.run(words, setup: setup)
        let asJson = try await PretendPhone.run(words + ["--json"], setup: setup)
        if asJson.text != asText.text {
            addText(command, args: args, flags: flags.merging(["json": true]) { $1 }, output: asJson)
        }
        addText(command, args: args, flags: flags, output: asText)
    }

    mutating func addRefusal(_ command: IosCommand) async throws {
        let words = command.words + command.arguments.filter(\.isRequired).map { _ in "x" }
        let output = try await PretendPhone.run(words, setup: setup)
        if output.exitCode == .denied {
            addText(command.name, output: output)
        }
    }

    mutating func add(_ command: String, args: [String] = [], flags: [String: Bool] = [:], fields: [Field]) {
        var all = [Field.text("command", command)]
        if !args.isEmpty {
            all.append(.list("args", args.map { CommandRecord.encode(.string($0)) }))
        }
        if !flags.isEmpty {
            all.append(Field(key: "flags", json: CommandRecord.encode(.object(flags.mapValues { $0 ? .bool(true) : .null }))))
        }
        lines.append("{" + (all + fields).map { "\"\($0.key)\":\($0.json)" }.joined(separator: ",") + "}")
    }

    private mutating func addText(_ command: String, args: [String] = [], flags: [String: Bool] = [:], output: PretendPhone.Output) {
        let exit = output.exitCode == .ok ? [] : [Field(key: "exit", json: String(output.exitCode.rawValue))]
        add(command, args: args, flags: flags, fields: [.text("text", output.text)] + exit)
    }

    static func buildNote(_ text: String, shown: Shown? = nil) -> String {
        let note = CommandRecord.encode(.string(text))
        return shown.map { "{\"when\":\"\($0.rawValue)\",\"text\":\(note)}" } ?? note
    }

    static func buildTemplate(_ row: String, naming keys: [String], fixed: [String: String] = [:]) throws -> Field {
        let values = fixed.merging(keys.map { ($0, "\"{\($0)}\"") }) { $1 }
        let filled = try values.reduce(row) { row, value in
            let pattern = try Regex("\"\(value.key)\":(\"[^\"]*\"|\\[[^\\]]*\\]|[^,}]+)")
            return row.replacing(pattern, with: "\"\(value.key)\":\(value.value)")
        }
        return Field(key: "row", json: filled)
    }
}
