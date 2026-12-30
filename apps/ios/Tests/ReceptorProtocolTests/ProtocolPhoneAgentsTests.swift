import Foundation
import Testing
@testable import ReceptorProtocol

private struct PhoneAgentsDocument: Decodable {
    struct Call: Decodable {
        let method: String
        let path: String
    }

    struct Enrol: Decodable {
        let field: String
    }

    struct Part: Decodable {
        let call: Call
        let refusals: [String]
        let replyFields: [String]?
        let refusalsThatKeepTheTicket: [String]?
    }

    let enrol: Enrol
    let list: Part
    let start: Part
    let finish: Part
    let refusalField: String
    let refusalStatuses: [String: Int]
    let unsupportedStatus: Int
}

@Suite("Protocol phone agents")
struct ProtocolPhoneAgentsTests {
    @Test("Paths, fields and refusals match phone-agents.json")
    func namesMatchProtocolFile() throws {
        let document = try ProtocolFiles.decode(PhoneAgentsDocument.self, from: "phone-agents.json")
        #expect(document.enrol.field == PhoneAgentsConstants.joinsAgentsField)
        #expect(document.list.call.path == PhoneAgentsConstants.listPath)
        #expect(document.start.call.path == "\(PhoneAgentsConstants.listPath)/{id}\(PhoneAgentsConstants.additionSuffix)")
        #expect(document.finish.call.path == "\(PhoneAgentsConstants.listPath)/{id}\(PhoneAgentsConstants.finishSuffix)")
        #expect([document.list, document.start, document.finish].map(\.call.method) == ["GET", "POST", "POST"])
        #expect(document.refusalField == PhoneAgentsConstants.refusalField)
        #expect(document.unsupportedStatus == PhoneAgentsConstants.unsupportedStatus)
        #expect(Set(document.refusalStatuses.keys) == Set(PhoneAgentsRefusal.allCases.map(\.rawValue)))
        #expect(document.finish.refusalsThatKeepTheTicket == PhoneAgentsRefusal.allCases.filter(\.keepsTheTicket).map(\.rawValue))
        #expect(document.start.replyFields?.prefix(1) == [PhoneAgentsConstants.ticketField])
    }
}
