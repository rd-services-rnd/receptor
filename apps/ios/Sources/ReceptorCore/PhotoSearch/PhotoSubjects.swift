import Foundation

public protocol PhotoSubjectCatalog: Sendable {
    func listKnownSubjects() -> [String]
}

public enum PhotoSubjects {
    public static let defaultMinConfidence: Float = 0.3
    public static let maxSuggestions = 5

    public static func normalizeWords(_ text: String) -> [String] {
        text.split { !$0.isLetter && !$0.isNumber }.map { $0.lowercased() }
    }

    public static func matchesLabel(_ label: String, queryWords: [String]) -> Bool {
        !queryWords.isEmpty && Set(normalizeWords(label)).isSuperset(of: queryWords)
    }

    public static func requireKnown(_ query: String, knownSubjects: [String]) throws -> [String] {
        let words = normalizeWords(query)
        guard !words.isEmpty else { throw UsageError("--subject needs a word") }
        if knownSubjects.contains(where: { matchesLabel($0, queryWords: words) }) { return words }
        let suggestions = suggestClosest(query, knownSubjects: knownSubjects)
        let closest = suggestions.isEmpty ? "" : " Closest: \(suggestions.joined(separator: ", "))."
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        throw UsageError("Unknown subject '\(trimmed)'.\(closest) Run 'receptor photos subjects' to see all.")
    }

    private struct Suggestion {
        let label: String
        let rank: Int
        let wordDistance: Int
        let labelDistance: Int

        var order: (Int, Int, Int, String, String) {
            (rank, wordDistance, labelDistance, label.lowercased(), label)
        }
    }

    public static func suggestClosest(_ query: String, knownSubjects: [String], maxCount: Int = maxSuggestions) -> [String] {
        let wanted = normalizeWords(query).joined(separator: " ")
        guard !wanted.isEmpty, maxCount > 0 else { return [] }
        let suggestions = Set(knownSubjects).map { label in
            let words = normalizeWords(label)
            let whole = words.joined(separator: " ")
            let prefix = whole.hasPrefix(wanted) || words.contains { $0.hasPrefix(wanted) }
            let rank = prefix ? 0 : (whole.contains(wanted) ? 1 : 2)
            let distance = editDistance(wanted, whole)
            let nearest = words.reduce(distance) { min($0, editDistance(wanted, $1)) }
            return Suggestion(label: label, rank: rank, wordDistance: nearest, labelDistance: distance)
        }
        return suggestions.sorted { $0.order < $1.order }.prefix(maxCount).map(\.label)
    }

    private static func editDistance(_ query: String, _ label: String) -> Int {
        let letters = Array(label.utf16)
        var row = Array(0...letters.count)
        for (i, letter) in query.utf16.enumerated() {
            var diagonal = row[0]
            row[0] = i + 1
            for j in letters.indices {
                let above = row[j + 1]
                row[j + 1] = letter == letters[j] ? diagonal : 1 + min(diagonal, above, row[j])
                diagonal = above
            }
        }
        return row[letters.count]
    }

    public static func listMatchingLabels(
        _ labels: [PhotoLabel], queryWords: [String], minConfidence: Float = defaultMinConfidence
    ) -> [String] {
        var seen = Set<String>()
        return labels.filter { $0.confidence >= minConfidence && matchesLabel($0.text, queryWords: queryWords) }
            .sorted { $0.confidence == $1.confidence ? $0.text < $1.text : $0.confidence > $1.confidence }
            .compactMap { seen.insert($0.text).inserted ? $0.text : nil }
    }

    public static func listSortedDistinct(_ knownSubjects: [String]) -> [String] {
        Set(knownSubjects).sorted()
    }
}
