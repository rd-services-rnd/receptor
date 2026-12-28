import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

struct PhotoTextSearchTests {
    private func find(_ text: String, _ query: String, _ maxChars: Int = PhotoTextSearch.maxSnippetChars) throws -> String? {
        PhotoTextSearch.findSnippet(rawText: text, queryTerms: try PhotoTextSearch.parseQueryTerms(query), maxChars: maxChars)
    }

    @Test func everyLiteralTermMustAppear() throws {
        #expect(try PhotoTextSearch.parseQueryTerms(" \tOne\n 2 ") == ["One", "2"])
        #expect(throws: UsageError("--text needs at least one word")) { try PhotoTextSearch.parseQueryTerms(" \n ") }
        #expect(try find("  C++\n costs\t£5.00 ", "£5.00 C++") == "C++ costs £5.00")
        #expect(try find("C++ costs £5x00", "£5.00") == nil)
        #expect(try find("Two birds", "two cats") == nil)
        #expect(try find("  ", "a") == nil)
        #expect(PhotoTextSearch.findSnippet(rawText: "some words", queryTerms: []) == nil)
    }

    @Test func unicodeLettersAndDigitsBoundWords() throws {
        #expect(try find("ÉCOLE 東京", "東京 école") == "ÉCOLE 東京")
        #expect(try find("école", "cole") == nil)
        #expect(try find("東京都", "東京") == nil)
        #expect(try find("cat٢", "cat") == nil)
        #expect(try find("12", "2") == nil)
        #expect(try find("cat-dog", "dog cat") == "cat-dog")
    }

    @Test func hiddenDigitsCannotAffectMatches() throws {
        let text = "Your verification code is 123456"
        for query in ["123456", "verification 123456", "654321"] { #expect(try find(text, query) == nil) }
        #expect(try find(text, "verification") == "Your verification code is [code hidden]")
        #expect(try find("Order 123456", "123456") == "Order 123456")
    }

    @Test func redactionSeesHintsOutsideExcerpt() throws {
        let text = "Login code " + String(repeating: "details ", count: 50) + "reference 123456"
        #expect(try find(text, "123456") == nil)
        let snippet = try #require(try find(text, "reference"))
        #expect(snippet.contains("reference [code hidden]"))
        #expect(!snippet.contains("Login"))
        #expect(!snippet.contains("123456"))
    }

    @Test func earliestTermAnchorsExcerptEvenWhenRequestedLast() throws {
        let text = String(repeating: "before ", count: 40) + "needle " + String(repeating: "after ", count: 40) + "other"
        let snippet = try #require(try find(text, "other needle"))
        #expect(snippet.count <= 120)
        #expect(snippet.hasPrefix("…before "))
        #expect(snippet.hasSuffix(" after…"))
        #expect(snippet.contains(" needle "))
        #expect(!snippet.contains("other"))
        #expect(try find(text, "missing needle") == nil)
    }

    @Test func limitsPreserveMatchesAndMarkCutEdges() throws {
        let cases: [(String, Int, String?)] = [
            ("needle followed by more words", 8, "needle…"), ("several preceding words needle", 8, "…needle"),
            ("before needle after", 8, "…needle…"), ("needle after", 7, "needle…"), ("before needle", 7, "…needle"),
            ("before needle after", 6, "needle"), ("before needle after", 3, "nee"), ("needle", 0, nil), ("needle", 6, "needle")
        ]
        for (text, limit, expected) in cases { #expect(try find(text, "needle", limit) == expected) }
    }
}
