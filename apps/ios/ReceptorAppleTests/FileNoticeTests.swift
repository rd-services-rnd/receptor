import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct FileNoticeTests {
    @Test func aRequestNoticeNamesTheAgentAndKeepsItsWordsInsideReceptor() throws {
        let request = FileRequest(id: "r1", connectionId: "c1", words: try RequestWords.parse("this year's invoices"), askedAtMs: 0)

        let notice = FileNotice.build(request, agentName: "Claude")

        #expect(notice.title == "Claude is asking for access")
        #expect(notice.body == NoticeText.accessLine)
        #expect(notice.threadId == FileNotice.requestThreadId)
    }

    private func buildLink(name: String) -> FileLink {
        FileLink(
            token: String(repeating: "t", count: 32),
            connectionId: "c1",
            path: "files/film.mov",
            name: name,
            version: FileVersion(sizeBytes: 1, modifiedMs: 1),
            expiresAtMs: 1,
            isOnce: false
        )
    }

    @Test func noticesShowHiddenCharactersAsCodes() throws {
        let request = FileRequest(id: "r1", connectionId: "c1", words: try .parse("tax files"), askedAtMs: 0)

        let asked = FileNotice.build(request, agentName: "Cla\u{200B}ude")

        #expect(asked.title == "Cla⟨U+200B⟩ude is asking for access")
        #expect(FileNotice.build(sending: buildLink(name: "a\u{202E}b.mov")).title == "Open Receptor to send a⟨U+202E⟩b.mov")
    }

    @Test func aSendNoticeAsksForReceptorToStayOpen() {
        let link = buildLink(name: "film.mov")

        let notice = FileNotice.build(sending: link)

        #expect(notice.title == "Open Receptor to send film.mov")
        #expect(notice.body == "Keep it open until it’s sent.")
        #expect(notice.id != link.token)
        #expect(notice.threadId == FileNotice.sendThreadId)
    }
}
