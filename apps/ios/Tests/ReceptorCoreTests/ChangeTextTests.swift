import Foundation
import Testing
@testable import ReceptorCore

struct ChangeTextTests {
    @Test func textUpToTheLimitIsKeptAndOneMoreIsRefused() throws {
        let line = String(repeating: "a", count: ChangeText.lineLimit)
        let notes = String(repeating: "é", count: ChangeText.notesLimit)
        #expect(try ChangeText.parseLine(line, option: "title") == line)
        #expect(try ChangeText.parseNotes(notes, option: "notes") == notes)
        #expect(throws: UsageError("--title can hold at most 500 characters")) {
            try ChangeText.parseLine(line + "a", option: "title")
        }
        #expect(throws: UsageError("--notes can hold at most 5000 characters")) {
            try ChangeText.parseNotes(notes + "a", option: "notes")
        }
    }

    @Test(arguments: [
        ("a\u{202E}b", "a⟨U+202E⟩b"), ("a\u{200B}b", "a⟨U+200B⟩b"), ("a\u{0007}b", "a⟨U+0007⟩b"), ("a\u{2066}b", "a⟨U+2066⟩b"),
        ("a\u{2028}b", "a⟨U+2028⟩b"), ("a\u{FEFF}b", "a⟨U+FEFF⟩b"), ("a\u{E0041}b", "a⟨U+E0041⟩b"),
    ])
    func hiddenCharactersAreRefusedInNewTextAndShownInOldText(text: String, shown: String) {
        #expect(throws: UsageError.self) { try ChangeText.parseLine(text, option: "title") }
        #expect(throws: UsageError.self) { try ChangeText.parseNotes(text, option: "notes") }
        #expect(ChangeText.toShown(text) == shown)
    }

    @Test func emojiAndJoinedScriptsAreOrdinaryText() throws {
        for text in ["👩‍👩‍👧 school", "❤️", "می‌خواهم", "සිංහල", "Zoë’s café"] {
            #expect(try ChangeText.parseLine(text, option: "title") == text)
            #expect(ChangeText.toShown(text) == text)
        }
    }

    @Test func aLineHoldsNoBreakAndNotesDo() throws {
        #expect(throws: UsageError.self) { try ChangeText.parseLine("a\nb", option: "title") }
        #expect(try ChangeText.parseNotes("a\nb", option: "notes") == "a\nb")
        #expect(throws: UsageError("--title can't be empty")) { try ChangeText.parseRequiredLine("  ", option: "title") }
    }

    @Test func longOldTextSaysHowMuchIsLeftOut() {
        let shown = ChangeText.toShown(String(repeating: "a", count: ChangeText.notesLimit + 7))
        #expect(shown.hasSuffix("a… and 7 more characters"))
    }

    @Test func newNotesAreNeverCutHoweverManyCodesTheyNeed() throws {
        let notes = try ChangeText.parseNotes(String(repeating: "a\u{2800}", count: ChangeText.notesLimit / 2), option: "notes")
        #expect(ChangeText.toShown(notes) == String(repeating: "a⟨U+2800⟩", count: ChangeText.notesLimit / 2))
    }

    @Test func linksAreWebAddresses() throws {
        #expect(try ChangeText.parseWebAddress("https://example.com/a?b=1", option: "url") == "https://example.com/a?b=1")
        #expect(try ChangeText.parseWebAddress("", option: "url").isEmpty)
        for text in ["example.com", "javascript:alert(1)", "tel:0491570006", "https://", "shortcuts://run"] {
            #expect(throws: UsageError.self) { try ChangeText.parseWebAddress(text, option: "url") }
        }
    }
}
