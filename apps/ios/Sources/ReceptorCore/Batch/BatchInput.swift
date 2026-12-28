import Foundation

struct BatchInput: Sendable {
    static let maxSteps = 50
    private static let commentStart = "#"

    let steps: [Result<[String], UsageError>]

    static func parse(_ stdin: String?) throws -> BatchInput {
        let lines = (stdin ?? "")
            .replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")
            .components(separatedBy: "\n")
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty && !$0.hasPrefix(commentStart) }
        guard !lines.isEmpty else {
            throw UsageError("no steps: give one receptor command per line on stdin")
        }
        guard lines.count <= maxSteps else {
            throw UsageError("at most \(maxSteps) steps in one batch (this has \(lines.count))")
        }
        return BatchInput(steps: lines.map { line in
            Result { () throws(UsageError) in try parseWords(line) }
        })
    }

    private static func parseWords(_ line: String) throws(UsageError) -> [String] {
        let words = try BatchWords.parse(line)
        let argv = words.first == IosCommand.linePrefix ? Array(words.dropFirst()) : words
        guard argv.first != IosCommand.batch.name else {
            throw UsageError("a batch can't contain another batch")
        }
        return argv
    }
}
