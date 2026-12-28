import Foundation
import ReceptorCore

struct CommandPrinter: Sendable {
    static let bigOutputBytes = ReplyFit.maxBytes
    static let previewLines = 10
    static let noneText = "(none)"
    static let jsonLinesExtension = "jsonl"
    static let tableExtension = "tsv"

    let command: IosCommand
    let isJson: Bool
    let fields: [String]?
    let limit: Int
    let outPath: String?
    let files: any OutputFiles

    static func parse(_ call: IosCommandCall, files: any OutputFiles) throws -> CommandPrinter {
        let fields = call.args.findOpt("fields").map { raw in
            raw.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
        }
        return CommandPrinter(
            command: call.command,
            isJson: call.isJson || call.command == .photosSave || call.command.changeKind != nil,
            fields: fields,
            limit: try ListLimit.find(call.command).apply(call.args.findInt("limit")),
            outPath: call.args.findOpt("out"),
            files: files
        )
    }

    func render(_ record: CommandRecord) -> String {
        let shown = select(record)
        return (isJson ? shown.toJsonLine() : shown.toPlainLines()) + "\n"
    }

    func renderList(_ records: [CommandRecord]) -> String {
        let rows = records.prefix(limit).map(select)
        if isJson {
            return rows.map { $0.toJsonLine() + "\n" }.joined()
        }
        var columns: [String] = []
        for key in rows.flatMap(\.keys) where !columns.contains(key) {
            columns.append(key)
        }
        var text = columns.joined(separator: "\t") + "\n"
        for row in rows {
            text += columns.map { Self.toCell(row.find($0)) }.joined(separator: "\t") + "\n"
        }
        return text
    }

    func emit(_ record: CommandRecord) -> CommandOutcome {
        .ok(render(record))
    }

    func emitList(
        _ records: [CommandRecord],
        empty: String = noneText,
        note: String? = nil,
        environment: CommandEnvironment
    ) throws -> CommandOutcome {
        let listed = try emitRecords(records, empty: empty, environment: environment)
        guard let note else {
            return listed
        }
        return .ok(listed.output + (isJson ? CommandRecord(["note": .string(note)]).toJsonLine() : note) + "\n")
    }

    private func emitRecords(_ records: [CommandRecord], empty: String, environment: CommandEnvironment) throws -> CommandOutcome {
        let count = min(records.count, limit)
        if count == 0 && !isJson {
            return .ok(empty + "\n")
        }
        let text = renderList(records)
        guard outPath != nil || text.utf8.count > Self.bigOutputBytes else {
            return .ok(text)
        }
        let name = outPath ?? OutputFileName.build(
            command: command,
            nowMs: environment.clock.nowMs(),
            fileExtension: isJson ? Self.jsonLinesExtension : Self.tableExtension
        )
        let written = try files.write(Data(text.utf8), to: name)
        let summary = "\(count) items (\(text.utf8.count / 1024) KB) written to \(written)\n"
        guard outPath == nil else {
            return .ok(summary)
        }
        let previewCount = Self.previewLines + (isJson ? 0 : 1)
        let preview = text.split(separator: "\n", omittingEmptySubsequences: false).prefix(previewCount)
        return .ok(summary + "First lines:\n" + preview.joined(separator: "\n") + "\n")
    }

    private func select(_ record: CommandRecord) -> CommandRecord {
        fields.map(record.select) ?? record
    }

    private static func toCell(_ value: JsonValue?) -> String {
        guard let value else {
            return ""
        }
        return CommandRecord.toPlain(value)
            .replacingOccurrences(of: "\t", with: " ")
            .replacingOccurrences(of: "\n", with: " ")
    }
}
