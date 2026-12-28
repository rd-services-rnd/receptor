import Foundation

enum HealthWriteInput {
    static let maxRecords = 20
    static let stdinWord = "-"
    private static let fromOption = "from"

    static func parse(_ call: IosCommandCall, time: HealthTimes) throws -> [HealthDraft] {
        let type = try HealthType.parseWritable(
            try call.args.getPositional(at: 0, label: "record type (weight, body_fat, exercise or nutrition)")
        )
        guard let from = call.args.findOpt(fromOption) else {
            return [try HealthEntryInput(type: type, fields: listFields(call.args), time: time).parse()]
        }
        guard from == stdinWord else {
            throw UsageError("--from takes - (stdin); use: --from - <<'EOF'")
        }
        guard listFields(call.args).isEmpty else {
            throw UsageError("with --from -, put every value in the JSON lines")
        }
        return try parseRecords(call.stdin ?? "", type: type, time: time)
    }

    private static func listFields(_ args: ParsedArgs) -> [String: String] {
        let names = [HealthEntryInput.idOption] + HealthEntryInput.optionNames
        return Dictionary(names.compactMap { name in args.findOpt(name).map { (name, $0) } }, uniquingKeysWith: { first, _ in first })
    }

    private static func parseRecords(_ text: String, type: HealthType, time: HealthTimes) throws -> [HealthDraft] {
        let lines = text.split(whereSeparator: \.isNewline).filter { !$0.allSatisfy(\.isWhitespace) }
        guard !lines.isEmpty else {
            throw UsageError("no records to write")
        }
        guard lines.count <= maxRecords else {
            throw UsageError("at most \(maxRecords) records in one call, so the owner can see every one before approving")
        }
        let drafts = try lines.enumerated().map { index, line in
            let fields = try parseFields(String(line), number: index + 1)
            do {
                return try HealthEntryInput(type: type, fields: fields, time: time).parse()
            } catch let error as UsageError {
                throw UsageError("item \(index + 1): \(error.message)")
            }
        }
        guard Set(drafts.map(\.id)).count == drafts.count else {
            throw UsageError("two records have the same id")
        }
        return drafts
    }

    private static func parseFields(_ line: String, number: Int) throws -> [String: String] {
        guard let object = findObject(line) else {
            throw UsageError("line \(number) isn't a JSON object")
        }
        return try object.reduce(into: [:]) { fields, item in
            switch item.value {
            case .string(let text): fields[item.key] = text
            case .int(let value): fields[item.key] = String(value)
            case .double(let value): fields[item.key] = String(value)
            case .null: break
            case .bool, .array, .object: throw UsageError("line \(number): \(item.key) needs text or a number")
            }
        }
    }

    private static func findObject(_ line: String) -> [String: JsonValue]? {
        guard case .object(let object) = try? JSONDecoder().decode(JsonValue.self, from: Data(line.utf8)) else {
            return nil
        }
        return object
    }
}
