import Foundation

public enum ApprovalRefusal: String, CaseIterable, Sendable {
    case offline
    case updateNeeded = "update_needed"
    case pairingClosed = "pairing_closed"
    case noReceipt = "no_receipt"
    case approvalExpired = "approval_expired"
    case clientUnreadable = "client_unreadable"
    case paused
    case declined
    case expired
    case overLimit = "over_limit"
    case invalidReply = "invalid_reply"
}

public enum DeviceSetsConstants {
    public static let refusalHeader = "x-receptor-refusal"
    public static let connectionRefField = "connection_ref"
    public static let approvalHeader = "x-receptor-approval"
    public static let approvalVersion = "1"
    public static let approvalTimeoutMs: Int64 = 180_000
    public static let receiptTimeoutMs: Int64 = 10_000
    public static let supportHeader = "x-receptor-device-sets"
    public static let taintHeader = "x-receptor-read-on"
    public static let endField = "readUntrusted"
    public static let transferPath = "/f/device."
    public static let proofHeader = "x-receptor-transfer"
    public static let sourceHeader = "x-receptor-source"
    public static let filenameHeader = "x-receptor-filename"
    public static let fetchCommand = "files fetch"
    public static let fetchAuditAction = "files.fetch"
}

public struct DeviceSetsGatewayContract: Codable, Sendable, Equatable {
    public let connectionRefField: String
    public let supportHeader: String
    public let taintHeader: String
    public let endField: String
}

public struct DeviceSetsTransferContract: Codable, Sendable, Equatable {
    public let path: String
    public let proof: String
    public let source: String
    public let filename: String
}

public struct DeviceSetsFetchContract: Codable, Sendable, Equatable {
    public let name: String
    public let flags: [String: Bool]
    public let audit: String
}

public struct DeviceSetsFilesContract: Codable, Sendable, Equatable {
    public let fetch: DeviceSetsFetchContract
}

public struct DeviceSetApprovalContract: Codable, Sendable, Equatable {
    public let refusalHeader: String
    public let header: String
    public let version: String
    public let fields: [String]
    public let receipt: String
    public let receiptTimeoutMs: Int64
    public let approvalTimeoutMs: Int64
    public let reasons: [String]
}

public struct DeviceSetsDocument: Codable, Sendable, Equatable {
    public let approval: DeviceSetApprovalContract
    public let gateway: DeviceSetsGatewayContract
    public let transfer: DeviceSetsTransferContract
    public let files: DeviceSetsFilesContract
}
