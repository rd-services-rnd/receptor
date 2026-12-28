import Foundation
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

@MainActor
struct ViewRequestTests {
    enum ChangeWhileAsked: CaseIterable {
        case linkNowLeadsToAnotherFile
        case linkedFolderNowLeadsToAnotherFolder
        case fileReplaced
        case fileDeleted
        case fileNowAFolder

        var path: String {
            self == .linkedFolderNowLeadsToAnotherFolder ? "files/Album/plan.txt" : "files/holiday.txt"
        }

        func make(in files: SharedFilesFixture) throws {
            let manager = FileManager.default
            let link = files.getUrl("files/holiday.txt")
            let target = files.getUrl("files/Trip/plan.txt")
            switch self {
            case .linkNowLeadsToAnotherFile:
                try manager.removeItem(at: link)
                try manager.createSymbolicLink(at: link, withDestinationURL: files.getUrl("files/Private/plan.txt"))
            case .linkedFolderNowLeadsToAnotherFolder:
                try manager.removeItem(at: files.getUrl("files/Album"))
                try manager.createSymbolicLink(at: files.getUrl("files/Album"), withDestinationURL: files.getUrl("files/Private"))
            case .fileReplaced:
                try Data("payroll, a different file".utf8).write(to: target, options: .atomic)
            case .fileDeleted:
                try manager.removeItem(at: target)
            case .fileNowAFolder:
                try manager.removeItem(at: target)
                try manager.createDirectory(at: target, withIntermediateDirectories: true)
            }
        }
    }

    private func build() throws -> RequestFixture {
        let fixture = try RequestFixture()
        let files = fixture.sharing.fixture
        for path in ["files/Trip/plan.txt", "picked/Invoices/2026/may.txt", "picked/one.txt", "out/c1/report.txt"] {
            try files.write("one\ntwo\nthree\n", at: path)
        }
        try files.write("payroll", at: "files/Private/plan.txt")
        try files.write("payroll", at: "elsewhere/plan.txt")
        try files.share("picked/Invoices", id: "i1")
        try files.share("picked/one.txt", id: "i2")
        for (link, target) in [
            ("files/holiday.txt", "files/Trip/plan.txt"), ("files/Album", "files/Trip"), ("files/away.txt", "elsewhere/plan.txt"),
        ] {
            try FileManager.default.createSymbolicLink(at: files.getUrl(link), withDestinationURL: files.getUrl(target))
        }
        return fixture
    }

    private func text(_ reply: ToolResult) -> String {
        reply.content.compactMap { $0["text"]?.stringValue }.joined()
    }

    @Test(arguments: [
        ("files/Trip/plan.txt", "plan.txt", "files/Trip"),
        ("files/holiday.txt", "plan.txt", "files/Trip"),
        ("files/Album/plan.txt", "plan.txt", "files/Trip"),
        ("shared/Invoices/2026/may.txt", "may.txt", "shared/Invoices/2026"),
        ("shared/one.txt", "one.txt", "shared"),
        ("out/report.txt", "report.txt", "out"),
    ])
    func aViewShowsTheFileAndFolderThatAreReallyRead(typed: String, name: String, folder: String) async throws {
        let fixture = try build()
        defer { fixture.delete() }

        let request = try await fixture.askToView(typed)

        #expect(RequestRow.list(request, modeLabel: nil) == [
            .fact(label: "File", value: name),
            .fact(label: "Folder", value: folder),
            .command("view \(typed)"),
            .fact(label: "Uses", value: IosAbility.files.label),
        ])
    }

    @Test func aViewShowsEveryOptionAndActivityKeepsTheShortLine() async throws {
        let fixture = try build()
        defer { fixture.delete() }

        let request = try await fixture.askToView(
            "files/Trip/plan.txt",
            options: ["lines": .string("2-3"), "crop": .string("1, 2, 30, 40"), "max_px": .int(800)]
        )

        #expect(request.commandLine == "view files/Trip/plan.txt lines=\"2-3\" crop=\"1,2,30,40\" max_px=800")
        #expect(fixture.listAuditDetails() == ["Claude: view files/Trip/plan.txt"])
    }

    @Test(arguments: [
        ("files/Trip/plan.txt", ["lines": JsonValue.string("90-10")], "lines: the end comes before the start"),
        ("files/Trip/plan.txt", ["crop": JsonValue.string("1,2,3")], "crop is x,y,w,h in pixels"),
        ("files/nothing.txt", [:], "No such file: files/nothing.txt"),
        ("files/Trip", [:], "Can't show files/Trip: it's a folder. Use receptor files list files/Trip."),
    ])
    func aViewThatCannotWorkIsRefusedBeforeTheOwnerIsAsked(
        path: String,
        options: [String: JsonValue],
        message: String
    ) async throws {
        let fixture = try build()
        defer { fixture.delete() }

        let (request, reply) = try await fixture.view(path, options: options) { false }

        #expect(request == nil)
        #expect(reply.isError)
        #expect(text(reply) == message)
    }

    @Test func aViewThatLeadsOutsideItsRootIsRefusedBeforeTheOwnerIsAsked() async throws {
        let fixture = try build()
        defer { fixture.delete() }

        let (request, reply) = try await fixture.view("files/away.txt") { false }

        #expect(request == nil)
        #expect(reply.isError)
        #expect(!text(reply).contains("payroll"))
    }

    @Test(arguments: ["files/holiday.txt", "shared/Invoices/2026/may.txt"])
    func anApprovedViewReadsTheLinesThatWereShown(path: String) async throws {
        let fixture = try build()
        defer { fixture.delete() }

        let (request, reply) = try await fixture.view(path, options: ["lines": .string("2-3")]) { true }

        #expect(request?.commandLine == "view \(path) lines=\"2-3\"")
        #expect(!reply.isError)
        #expect(text(reply).hasPrefix("two\nthree\n["))
    }

    @Test(arguments: ChangeWhileAsked.allCases)
    func aFileThatChangesWhileTheOwnerDecidesIsNotRead(change: ChangeWhileAsked) async throws {
        let fixture = try build()
        defer { fixture.delete() }

        let (request, reply) = try await fixture.view(change.path) {
            try change.make(in: fixture.sharing.fixture)
            return true
        }

        #expect(request != nil)
        #expect(reply.isError)
        #expect(text(reply) == "No such file: \(change.path)")
    }

    @Test func aLinkThatLeavesItsRootWhileTheOwnerDecidesIsNotRead() async throws {
        let fixture = try build()
        defer { fixture.delete() }
        let files = fixture.sharing.fixture

        let (request, reply) = try await fixture.view("files/holiday.txt") {
            try FileManager.default.removeItem(at: files.getUrl("files/holiday.txt"))
            try FileManager.default.moveItem(at: files.getUrl("files/away.txt"), to: files.getUrl("files/holiday.txt"))
            return true
        }

        #expect(request != nil)
        #expect(reply.isError)
        #expect(!text(reply).contains("payroll"))
        #expect(text(reply).contains("Receptor can't reach files/holiday.txt."))
    }
}
