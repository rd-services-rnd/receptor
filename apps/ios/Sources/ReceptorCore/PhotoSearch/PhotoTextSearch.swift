import Foundation

public enum PhotoTextSearch {
    public static let maxSnippetChars = 120

    public static func parseQueryTerms(_ query: String) throws -> [String] {
        let terms = query.split(whereSeparator: \.isWhitespace).map(String.init)
        guard !terms.isEmpty else { throw UsageError("--text needs at least one word") }
        return terms
    }

    public static func findSnippet(
        rawText: String, queryTerms: [String], maxChars: Int = maxSnippetChars, recordFailure: FailureRecorder = { _ in }
    ) -> String? {
        guard let redacted = Redact.codes(rawText) else { return nil }
        let text = redacted.split(whereSeparator: \.isWhitespace).joined(separator: " ")
        guard !text.isEmpty, maxChars > 0 else { return nil }
        var earliest: Range<String.Index>?
        for term in queryTerms {
            guard let first = term.first, let last = term.last else { return nil }
            let before = first.isLetter || first.isNumber ? #"(?<![\p{L}\p{N}])"# : ""
            let after = last.isLetter || last.isNumber ? #"(?![\p{L}\p{N}])"# : ""
            let pattern = before + NSRegularExpression.escapedPattern(for: term) + after
            let expression: NSRegularExpression
            do {
                expression = try NSRegularExpression(pattern: pattern, options: .caseInsensitive)
            } catch {
                recordFailure("Photo text pattern unavailable")
                return nil
            }
            guard let match = expression.firstMatch(in: text, range: NSRange(text.startIndex..., in: text)),
                  let range = Range(match.range, in: text) else { return nil }
            if range.lowerBound < (earliest?.lowerBound ?? text.endIndex) { earliest = range }
        }
        guard let earliest else { return nil }
        guard text.count > maxChars else { return text }
        let start = text.distance(from: text.startIndex, to: earliest.lowerBound)
        let length = text.distance(from: earliest.lowerBound, to: earliest.upperBound)
        return excerpt(Array(text), match: start..<(start + length), maxChars: maxChars)
    }

    private static func excerpt(_ text: [Character], match: Range<Int>, maxChars: Int) -> String {
        if match.count == maxChars - 1 {
            let term = String(text[match])
            return match.lowerBound == 0 ? term + "…" : "…" + term
        }
        if match.count >= maxChars { return String(text[match].prefix(maxChars)) }
        let room = maxChars - 2
        var start = max(0, min(match.lowerBound - (room - match.count) / 2, text.count - room))
        var end = start + room
        if start == 0 {
            end += 1
        } else if end == text.count {
            start -= 1
        }
        if start > 0, text[start - 1] != " ", let space = text[start..<match.lowerBound].firstIndex(of: " ") {
            start = space + 1
        }
        if end < text.count, text[end] != " ", let space = text[match.upperBound..<end].lastIndex(of: " ") {
            end = space
        }
        let body = String(text[start..<end]).trimmingCharacters(in: .whitespaces)
        return (start > 0 ? "…" : "") + body + (end < text.count ? "…" : "")
    }
}
