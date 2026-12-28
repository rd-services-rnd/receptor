import Testing
@testable import ReceptorCore

@Suite("Names of uploaded files") struct UploadNameTests {
    @Test("A name keeps its last part, and only characters that are safe in a file name", arguments: [
        ("a b (1).txt", "a b (1).txt"),
        ("../../etc/passwd", "passwd"),
        ("C:\\Users\\sam\\cv.pdf", "cv.pdf"),
        (".hidden", "hidden"),
        ("..", "upload-7"),
        ("folder/", "upload-7"),
        ("", "upload-7"),
        ("a:b*c?.txt", "a_b_c_.txt"),
        ("a\u{202E}b\n.txt", "a_b_.txt"),
        ("cafe\u{301}.txt", "caf\u{E9}.txt"),
        ("雪.txt", "雪.txt"),
    ])
    func names(raw: String, name: String) {
        #expect(UploadName.parse(raw, nowMs: 7).value == name)
    }

    @Test("A long name is cut to what iOS can store, with room for a number")
    func longNames() {
        #expect(UploadName.parse(String(repeating: "a", count: 300), nowMs: 7).value.count == UploadName.maxLength)
        #expect(UploadName.parse(String(repeating: "雪", count: 300), nowMs: 7).value.utf8.count == 198)
        #expect(UploadName.parse(nil, nowMs: 7).value == "upload-7")
    }

    @Test("Another file with the same name gets a number before its ending")
    func candidates() {
        let name = UploadName.parse("a.tar.gz", nowMs: 7)
        #expect([0, 1, 12].map(name.buildCandidate) == ["a.tar.gz", "a.tar-1.gz", "a.tar-12.gz"])
        #expect(UploadName.parse("notes", nowMs: 7).buildCandidate(attempt: 2) == "notes-2")
    }
}
