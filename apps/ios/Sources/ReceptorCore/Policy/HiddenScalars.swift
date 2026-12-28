struct HiddenScalars {
    private static let blackFlag: Unicode.Scalar = "\u{1F3F4}"
    private static let flagEnd: Unicode.Scalar = "\u{E007F}"
    private static let flagLetters: ClosedRange<Unicode.Scalar> = "\u{E0020}"..."\u{E007E}"
    private static let maxFlagLetters = 6
    private static let joiner: Unicode.Scalar = "\u{200D}"
    private static let nonJoiner: Unicode.Scalar = "\u{200C}"
    private static let presentationSelectors: ClosedRange<Unicode.Scalar> = "\u{FE00}"..."\u{FE0F}"
    private static let letterSelectors: [ClosedRange<Unicode.Scalar>] = [
        "\u{180B}"..."\u{180D}", "\u{180F}"..."\u{180F}", "\u{E0100}"..."\u{E01EF}",
    ]
    private static let alwaysShown: [ClosedRange<Unicode.Scalar>] = [
        "\u{0009}"..."\u{000A}", "\u{0600}"..."\u{0605}", "\u{06DD}"..."\u{06DD}", "\u{08E2}"..."\u{08E2}",
    ]
    private static let alwaysHidden: [ClosedRange<Unicode.Scalar>] = [
        "\u{034F}"..."\u{034F}", "\u{115F}"..."\u{1160}", "\u{17B4}"..."\u{17B5}", "\u{180B}"..."\u{180F}",
        "\u{2065}"..."\u{2065}", "\u{2800}"..."\u{2800}", "\u{3164}"..."\u{3164}", presentationSelectors,
        "\u{FFA0}"..."\u{FFA0}", "\u{FFF0}"..."\u{FFF8}", "\u{E0000}"..."\u{E0FFF}",
    ]

    private let scalars: [Unicode.Scalar]
    private var flagTags: Range<Int> = 0..<0

    init(_ scalars: [Unicode.Scalar]) {
        self.scalars = scalars
    }

    mutating func listHidden() -> [Bool] {
        scalars.indices.map { index in
            if scalars[index] == Self.blackFlag {
                flagTags = findFlagTags(after: index)
            }
            return Self.isHidden(scalars[index]) && !isPartOfText(at: index)
        }
    }

    private static func isHidden(_ scalar: Unicode.Scalar) -> Bool {
        guard !isIn(alwaysShown, scalar) else {
            return false
        }
        switch scalar.properties.generalCategory {
        case .control, .format, .lineSeparator, .paragraphSeparator: return true
        default: return isIn(alwaysHidden, scalar)
        }
    }

    private func isPartOfText(at index: Int) -> Bool {
        guard index > 0 else {
            return false
        }
        let scalar = scalars[index]
        let before = scalars[index - 1]
        if scalar == Self.joiner || scalar == Self.nonJoiner {
            return index + 1 < scalars.count && Self.isJoining(scalar, before: before, after: scalars[index + 1])
        }
        if Self.presentationSelectors.contains(scalar) {
            return !Self.isHidden(before) && !before.properties.isWhitespace
        }
        if Self.isIn(Self.letterSelectors, scalar) {
            return before.properties.generalCategory == .otherLetter
        }
        return flagTags.contains(index)
    }

    private func findFlagTags(after flag: Int) -> Range<Int> {
        let start = flag + 1
        var end = start
        while end < scalars.count, end - start < Self.maxFlagLetters, Self.flagLetters.contains(scalars[end]) {
            end += 1
        }
        guard end > start, end < scalars.count, scalars[end] == Self.flagEnd else {
            return start..<start
        }
        return start..<(end + 1)
    }

    private static func isJoining(_ joint: Unicode.Scalar, before: Unicode.Scalar, after: Unicode.Scalar) -> Bool {
        if isJoinedLetter(before), isJoinedLetter(after) {
            return true
        }
        return joint == joiner && (isSymbol(before) || presentationSelectors.contains(before)) && isSymbol(after)
    }

    private static func isJoinedLetter(_ scalar: Unicode.Scalar) -> Bool {
        switch scalar.properties.generalCategory {
        case .otherLetter, .nonspacingMark, .spacingMark: true
        default: false
        }
    }

    private static func isSymbol(_ scalar: Unicode.Scalar) -> Bool {
        switch scalar.properties.generalCategory {
        case .otherSymbol, .mathSymbol, .modifierSymbol: true
        default: false
        }
    }

    private static func isIn(_ ranges: [ClosedRange<Unicode.Scalar>], _ scalar: Unicode.Scalar) -> Bool {
        ranges.contains { $0.contains(scalar) }
    }
}
