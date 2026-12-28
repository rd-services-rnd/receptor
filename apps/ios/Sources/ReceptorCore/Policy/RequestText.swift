public enum RequestText {
    private static let lineFeed: Unicode.Scalar = "\n"
    private static let carriageReturn: Unicode.Scalar = "\r"
    private static let tab: Unicode.Scalar = "\t"
    private static let maxLineBreaks = 4
    private static let maxSpaces = 40
    private static let hexRadix = 16
    private static let minCodeDigits = 4
    private static let reasonMaxCharacters = 140

    public static func toVisible(_ text: String) -> String {
        toString(shortenSpaces(shortenLineBreaks(codeHidden(joinLineEnds(Array(text.unicodeScalars))))))
    }

    public static func toVisibleLine(_ text: String) -> String {
        let code = buildCode(lineFeed, count: 1)
        return toString(toVisible(text).unicodeScalars.flatMap { $0 == lineFeed ? code : [$0] })
    }

    public static func toReason(_ text: String) -> String? {
        let start = String(String.UnicodeScalarView(text.unicodeScalars.prefix(reasonMaxCharacters)))
        let line = start.split(omittingEmptySubsequences: false, whereSeparator: \.isNewline).first ?? ""
        guard line.contains(where: { !$0.isWhitespace }) else {
            return nil
        }
        return toVisibleLine(String(line))
    }

    private static func joinLineEnds(_ scalars: [Unicode.Scalar]) -> [Unicode.Scalar] {
        scalars.indices.filter { index in
            let isLineEnd = scalars[index] == carriageReturn && index + 1 < scalars.count && scalars[index + 1] == lineFeed
            return !isLineEnd
        }.map { scalars[$0] }
    }

    private static func codeHidden(_ scalars: [Unicode.Scalar]) -> [Unicode.Scalar] {
        var hidden = HiddenScalars(scalars)
        let isHidden = hidden.listHidden()
        var shown: [Unicode.Scalar] = []
        var index = 0
        while index < scalars.count {
            guard isHidden[index] else {
                shown.append(scalars[index])
                index += 1
                continue
            }
            var end = index + 1
            while end < scalars.count, isHidden[end], scalars[end] == scalars[index] {
                end += 1
            }
            shown += buildCode(scalars[index], count: end - index)
            index = end
        }
        return shown
    }

    private static func shortenLineBreaks(_ scalars: [Unicode.Scalar]) -> [Unicode.Scalar] {
        var shown: [Unicode.Scalar] = []
        var index = 0
        while index < scalars.count {
            guard scalars[index] == lineFeed else {
                shown.append(scalars[index])
                index += 1
                continue
            }
            let breaks = findLineBreaks(scalars, from: index)
            if breaks.count > maxLineBreaks {
                shown += [lineFeed] + buildCode(lineFeed, count: breaks.count) + [lineFeed]
                index = breaks.end
            } else {
                shown.append(lineFeed)
                index += 1
            }
        }
        return shown
    }

    private static func findLineBreaks(_ scalars: [Unicode.Scalar], from start: Int) -> (count: Int, end: Int) {
        var count = 0
        var end = start
        var index = start
        while index < scalars.count, scalars[index] == lineFeed || isSpace(scalars[index]) {
            index += 1
            if scalars[index - 1] == lineFeed {
                count += 1
                end = index
            }
        }
        return (count, end)
    }

    private static func shortenSpaces(_ scalars: [Unicode.Scalar]) -> [Unicode.Scalar] {
        var shown: [Unicode.Scalar] = []
        var index = 0
        while index < scalars.count {
            var end = index
            while end < scalars.count, isSpace(scalars[end]) {
                end += 1
            }
            if end - index > maxSpaces {
                shown += buildCode(scalars[index], count: end - index)
                index = end
            } else {
                end = max(end, index + 1)
                shown += scalars[index..<end]
                index = end
            }
        }
        return shown
    }

    private static func isSpace(_ scalar: Unicode.Scalar) -> Bool {
        scalar == tab || scalar.properties.generalCategory == .spaceSeparator
    }

    private static func buildCode(_ scalar: Unicode.Scalar, count: Int) -> [Unicode.Scalar] {
        let digits = String(scalar.value, radix: hexRadix, uppercase: true)
        let padded = String(repeating: "0", count: max(0, minCodeDigits - digits.count)) + digits
        return Array((count == 1 ? "⟨U+\(padded)⟩" : "⟨U+\(padded) × \(count)⟩").unicodeScalars)
    }

    private static func toString(_ scalars: [Unicode.Scalar]) -> String {
        String(String.UnicodeScalarView(scalars))
    }
}
