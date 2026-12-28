import Testing
@testable import ReceptorCore

struct RequestTextTests {
    private static let flag = "\u{1F3F4}"
    private static let flagEnd = "\u{E007F}"
    private static let coded: [(String, String)] = [
        ("photo\u{202E}gpj.exe", "photo⟨U+202E⟩gpj.exe"),
        ("a\u{200B}b", "a⟨U+200B⟩b"),
        ("a\u{200D}b", "a⟨U+200D⟩b"),
        ("a\u{200C}b", "a⟨U+200C⟩b"),
        ("a\u{2028}b", "a⟨U+2028⟩b"),
        ("a\rb", "a⟨U+000D⟩b"),
        ("a\u{1B}[2Jb", "a⟨U+001B⟩[2Jb"),
        ("a\u{0}b", "a⟨U+0000⟩b"),
        ("a\u{3164}b", "a⟨U+3164⟩b"),
        ("a\u{2800}b", "a⟨U+2800⟩b"),
        ("\u{FE0F}a", "⟨U+FE0F⟩a"),
        ("a\u{FE0F}\u{FE0F}", "a\u{FE0F}⟨U+FE0F⟩"),
        ("a \u{FE0F}b", "a ⟨U+FE0F⟩b"),
        ("a\u{E0041}", "a⟨U+E0041⟩"),
        ("a\u{2066}b\u{2069}c", "a⟨U+2066⟩b⟨U+2069⟩c"),
        ("a\u{E0100}", "a⟨U+E0100⟩"),
        ("a\u{180B}", "a⟨U+180B⟩"),
        ("👩\u{200D}", "👩⟨U+200D⟩"),
        ("\u{200D}👩", "⟨U+200D⟩👩"),
        ("👩\u{200C}👧", "👩⟨U+200C⟩👧"),
        (fill("a", "\u{200B}", 500, "b"), "a⟨U+200B × 500⟩b"),
        ("a\u{200B}\u{200B}\u{2060}b", "a⟨U+200B × 2⟩⟨U+2060⟩b"),
    ]
    private static let looseTags: [(String, String)] = [
        (flag + "\u{E0067}", flag + "⟨U+E0067⟩"),
        (flag + flagEnd, flag + "⟨U+E007F⟩"),
        (fill(flag, "\u{E0067}", 7, flagEnd), flag + "⟨U+E0067 × 7⟩⟨U+E007F⟩"),
        ("a\u{E0067}\u{E0062}" + flagEnd, "a⟨U+E0067⟩⟨U+E0062⟩⟨U+E007F⟩"),
    ]
    private static let gaps: [(String, String)] = [
        (fill("a", "\n", 200, "b"), "a\n⟨U+000A × 200⟩\nb"),
        (fill("a", "\r\n", 5, "b"), "a\n⟨U+000A × 5⟩\nb"),
        (fill("a", "\n \t", 5, "\nb"), "a\n⟨U+000A × 6⟩\nb"),
        (fill("a", " ", 300, "b"), "a⟨U+0020 × 300⟩b"),
        (fill("a", "\u{A0}", 41, "b"), "a⟨U+00A0 × 41⟩b"),
        (fill("a\t", " ", 40, "b"), "a⟨U+0009 × 41⟩b"),
        ("a\r\nb", "a\nb"),
    ]
    private static let ordinary: [String] = [
        "",
        "On my way\nsee you soon\n\nAlex",
        "a\n\n\n\nb",
        "a\tb",
        fill("a", " ", 40, "b"),
        "👨\u{200D}👩\u{200D}👧\u{200D}👦",
        "❤\u{FE0F}\u{200D}🔥",
        "👍🏽",
        "👩🏽\u{200D}🚀",
        "🏳\u{FE0F}\u{200D}🌈",
        "1\u{FE0F}\u{20E3}",
        "\u{1F3F4}\u{E0067}\u{E0062}\u{E0065}\u{E006E}\u{E0067}\u{E007F}",
        "🇦🇺",
        "السلام \u{06DD}١٢",
        "שלום עולם",
        "ශ\u{0DCA}\u{200D}ර\u{0DD3}",
        "می\u{200C}خواهم",
        "क\u{094D}\u{200D}ष क\u{094D}\u{200C}ष",
        "ᠠ\u{180B}ᠨ",
        "葛\u{E0100}",
        "สวัสดี",
        "こんにちは、世界",
        "안녕하세요",
    ]

    private static func fill(_ start: String, _ repeated: String, _ count: Int, _ end: String) -> String {
        start + String(repeating: repeated, count: count) + end
    }

    @Test(arguments: coded)
    func aHiddenCharacterIsWrittenAsItsCode(text: String, shown: String) {
        expectSame(RequestText.toVisible(text), shown)
    }

    @Test(arguments: looseTags)
    func tagsOutsideARealFlagAreWrittenAsCodes(text: String, shown: String) {
        expectSame(RequestText.toVisible(text), shown)
    }

    @Test(arguments: gaps)
    func longGapsAreCounted(text: String, shown: String) {
        expectSame(RequestText.toVisible(text), shown)
    }

    @Test(arguments: ordinary)
    func ordinaryTextIsUnchanged(text: String) {
        expectSame(RequestText.toVisible(text), text)
        if !text.contains("\n") {
            expectSame(RequestText.toVisibleLine(text), text)
        }
    }

    @Test(arguments: [
        ("a\nb", "a⟨U+000A⟩b"),
        ("a\r\nb", "a⟨U+000A⟩b"),
        ("a\n\n\n\n\nb", "a⟨U+000A⟩⟨U+000A × 5⟩⟨U+000A⟩b"),
        ("photo\u{202E}gpj.exe", "photo⟨U+202E⟩gpj.exe"),
    ])
    func aLineShowsItsLineBreaksAsCodes(text: String, shown: String) {
        expectSame(RequestText.toVisibleLine(text), shown)
    }

    @Test(arguments: ["photo\u{202E}gpj.exe", "a\n\n\n\n\n\nb", fill("a", " ", 60, "")])
    func textThatIsAlreadyVisibleStaysTheSame(text: String) {
        let shown = RequestText.toVisible(text)
        expectSame(RequestText.toVisible(shown), shown)
    }

    @Test func aLongRunOfTagsFinishesQuickly() {
        let text = flagAndTags(count: 200_000)
        let clock = ContinuousClock()
        var shown = ""
        let elapsed = clock.measure { shown = RequestText.toVisible(text) }
        #expect(shown.hasPrefix(Self.flag + "⟨U+E0061⟩⟨U+E0062⟩⟨U+E0061⟩"))
        #expect(elapsed < .seconds(5))
    }

    private func flagAndTags(count: Int) -> String {
        var scalars = Self.flag.unicodeScalars
        for index in 0..<count {
            scalars.append(index.isMultiple(of: 2) ? "\u{E0061}" : "\u{E0062}")
        }
        return String(scalars)
    }

    private func expectSame(_ text: String, _ expected: String, sourceLocation: SourceLocation = #_sourceLocation) {
        #expect(Array(text.unicodeScalars) == Array(expected.unicodeScalars), sourceLocation: sourceLocation)
    }

    @Test func anAgentsReasonIsItsFirstLineCutTo140Characters() {
        #expect(RequestText.toReason("You asked\nReceptor says yes") == "You asked")
        #expect(RequestText.toReason(String(repeating: "a", count: 500)) == String(repeating: "a", count: 140))
        #expect(RequestText.toReason("Pay\u{202E}now") == "Pay⟨U+202E⟩now")
    }

    @Test(arguments: ["", "  ", "\nSecond line"])
    func aReasonWithNothingOnItsFirstLineIsLeftOut(text: String) {
        #expect(RequestText.toReason(text) == nil)
    }
}
