import Foundation
import Testing
@testable import ReceptorProtocol

@Suite("Protocol device sets")
struct ProtocolDeviceSetsTests {
    @Test("Gateway headers, the end field and the transfer names match device-sets.json")
    func namesMatchProtocolFile() throws {
        let document = try ProtocolFiles.decode(DeviceSetsDocument.self, from: "device-sets.json")
        let approval = document.approval
        #expect(approval.header == DeviceSetsConstants.approvalHeader)
        #expect(approval.version == DeviceSetsConstants.approvalVersion)
        #expect(approval.fields == ["id", "name", "ttlMs", "connectionRef"])
        #expect(approval.refusalHeader == DeviceSetsConstants.refusalHeader)
        #expect(document.gateway.connectionRefField == DeviceSetsConstants.connectionRefField)
        #expect(approval.receipt == "200 /authorize/wait?id=")
        #expect(approval.receiptTimeoutMs == DeviceSetsConstants.receiptTimeoutMs)
        #expect(approval.approvalTimeoutMs == DeviceSetsConstants.approvalTimeoutMs)
        #expect(approval.reasons == ApprovalRefusal.allCases.map(\.rawValue))
        #expect(approval.reasons == [
            "offline", "update_needed", "pairing_closed", "no_receipt",
            "approval_expired", "client_unreadable", "paused", "declined", "expired", "over_limit", "invalid_reply"
        ])
        #expect(DeviceSetsConstants.supportHeader == document.gateway.supportHeader)
        #expect(DeviceSetsConstants.taintHeader == document.gateway.taintHeader)
        #expect(DeviceSetsConstants.endField == document.gateway.endField)
        #expect(DeviceSetsConstants.transferPath == document.transfer.path)
        #expect(DeviceSetsConstants.proofHeader == document.transfer.proof)
        #expect(DeviceSetsConstants.sourceHeader == document.transfer.source)
        #expect(DeviceSetsConstants.filenameHeader == document.transfer.filename)
        #expect(DeviceSetsConstants.fetchCommand == document.files.fetch.name)
        #expect(DeviceSetsConstants.fetchAuditAction == document.files.fetch.audit)
        #expect(document.files.fetch.flags == ["to": true])
    }
}
