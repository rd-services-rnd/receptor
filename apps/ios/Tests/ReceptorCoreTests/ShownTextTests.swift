import Foundation
import Testing
@testable import ReceptorCore

@Suite("Names from outside") struct ShownTextTests {
    @Test("A file name can't hide its real ending or break the line")
    func hidden() {
        #expect(ShownText.clean("invoice\u{202E}fdp.exe") == "invoice fdp.exe")
        #expect(ShownText.clean(" a\n\nb ") == "a b")
        #expect(ShownText.clean("Café 2026.pdf") == "Café 2026.pdf")
    }

    @Test("An audit detail keeps the agent's name and the item's name apart")
    func detail() {
        let item = SharedItem(id: "i", name: "Tax: 2026", isFolder: true, bookmark: Data(), connectionIds: [])
        #expect(item.buildAuditDetail(scope: "Claude: work") == "Claude: work: Tax 2026")
    }
}
