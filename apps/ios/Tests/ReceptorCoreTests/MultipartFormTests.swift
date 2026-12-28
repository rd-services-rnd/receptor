import Foundation
import Testing
@testable import ReceptorCore

@Suite("Uploads from a browser form") struct MultipartFormTests {
    private static let type = "multipart/form-data; boundary=----form42"

    private static func find(_ body: String, contentType: String = type) -> [MultipartForm.File]? {
        MultipartForm.find(contentType: contentType, body: Data(body.utf8))?.files
    }

    private static func part(_ disposition: String, _ body: String) -> String {
        "------form42\r\nContent-Disposition: form-data; \(disposition)\r\nContent-Type: text/plain\r\n\r\n\(body)\r\n"
    }

    @Test("Each file comes with its name and exact bytes, and other fields are left out")
    func files() throws {
        let body = Self.part("name=\"note\"", "hi") + Self.part("name=\"file\"; filename=\"a.txt\"", "one\r\n--two\r\n")
            + Self.part("name=\"file\"; filename=\"\"", "") + Self.part("filename=b.txt; name=file", "") + "------form42--\r\n"
        #expect(Self.find(body) == [
            MultipartForm.File(name: "a.txt", bytes: Data("one\r\n--two\r\n".utf8)),
            MultipartForm.File(name: "b.txt", bytes: Data()),
        ])
    }

    @Test("Bytes that aren't text arrive unchanged")
    func binary() throws {
        let bytes = Data((0...255).map(UInt8.init))
        let body = Data("------form42\r\nContent-Disposition: form-data; name=\"f\"; filename=\"b\"\r\n\r\n".utf8)
            + bytes + Data("\r\n------form42--".utf8)
        #expect(MultipartForm.find(contentType: Self.type, body: body)?.files.first?.bytes == bytes)
        let slice = (Data("xx".utf8) + body).dropFirst(2)
        #expect(MultipartForm.find(contentType: Self.type, body: slice)?.files.first?.bytes == bytes)
    }

    @Test("A quoted boundary and an escaped file name are read", arguments: [
        ("a\\\"b;c.txt", "a\"b;c.txt"), ("é.txt", "é.txt"), ("a%22.txt", "a%22.txt"),
    ])
    func quoting(sent: String, name: String) {
        let files = Self.find(
            "preamble\r\n" + Self.part("name=\"f\"; filename=\"\(sent)\"", "x") + "------form42--",
            contentType: "Multipart/Form-Data; charset=utf-8; Boundary=\"----form42\""
        )
        #expect(files?.map(\.name) == [name])
    }

    @Test("A form that is cut off or has no boundary holds nothing", arguments: [
        "", "no form here", "------form42", "------form42\r\nContent-Disposition: form-data; filename=\"a\"\r\n\r\nhalf",
        "------form42x\r\n\r\n\r\n", "------form42--x",
    ])
    func malformed(body: String) {
        #expect(Self.find(body) == nil)
    }

    @Test("A line that only starts like the boundary stays in the file", arguments: [
        "x", "--x", "-", "-- ", " x", "\t--", "\n", "\rx",
    ])
    func lookalikeInAFile(after: String) {
        let text = "one\r\n------form42\(after)\r\ntwo"
        let body = Self.part("name=\"f\"; filename=\"a.txt\"", text) + Self.part("name=\"f\"; filename=\"b.txt\"", "three") + "------form42--"
        #expect(Self.find(body) == [
            MultipartForm.File(name: "a.txt", bytes: Data(text.utf8)),
            MultipartForm.File(name: "b.txt", bytes: Data("three".utf8)),
        ])
    }

    @Test("A line before the form that only starts like the boundary is skipped", arguments: ["x", "--x", " x"])
    func lookalikeBeforeTheForm(after: String) {
        let form = Self.part("name=\"f\"; filename=\"a.txt\"", "one") + "------form42--"
        #expect(Self.find("------form42\(after)\r\n" + form)?.map(\.name) == ["a.txt"])
        #expect(Self.find("hello\r\n------form42\(after)\r\n" + form)?.map(\.name) == ["a.txt"])
    }

    @Test("Spaces and tabs may follow the boundary, and anything may follow the end of the form")
    func paddingAndEpilogue() {
        let first = Self.part("name=\"f\"; filename=\"a.txt\"", "one").replacing("form42\r\n", with: "form42 \t \r\n")
        let form = first + Self.part("name=\"f\"; filename=\"b.txt\"", "two").replacing("form42\r\n", with: "form42\t\r\n") + "------form42--\r\n"
        #expect(Self.find(form + "epilogue\r\n------form42\r\n")?.map(\.name) == ["a.txt", "b.txt"])
    }

    @Test("Megabytes of lines that look like the boundary are read in one pass", .timeLimit(.minutes(1)))
    func manyLookalikes() {
        let lookalike = "\r\n------form42" + String(repeating: " ", count: 40) + "x"
        let bytes = Data(String(repeating: lookalike, count: 60_000).utf8) + Data(String(repeating: " ", count: 1_000_000).utf8)
        let body = Data("------form42\r\nContent-Disposition: form-data; filename=\"a\"\r\n\r\n".utf8) + bytes + Data("\r\n------form42--".utf8)
        #expect(MultipartForm.find(contentType: Self.type, body: body)?.files.map(\.bytes) == [bytes])
    }

    @Test("A missing, empty or overlong boundary is refused", arguments: ["", "; boundary=", "; boundary=\(String(repeating: "a", count: 71))"])
    func badBoundary(parameters: String) {
        #expect(Self.find("--\r\n\r\n\r\n----", contentType: "multipart/form-data" + parameters) == nil)
    }

    @Test("Only the form type is read as a form")
    func types() {
        #expect(MultipartForm.isForm(contentType: "multipart/form-data;boundary=a"))
        #expect(!MultipartForm.isForm(contentType: "multipart/mixed; boundary=a"))
        #expect(!MultipartForm.isForm(contentType: nil))
    }
}
