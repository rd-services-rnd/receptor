import Foundation
import ReceptorProtocol

public struct NamedApproval: Sendable {
    private struct Notice: Decodable {
        let id: String
        let name: String
        let ttlMs: Int64
        let connectionRef: String?

        enum CodingKeys: String, CodingKey {
            case id, name, ttlMs, connectionRef
        }

        init(from decoder: Decoder) throws {
            let fields = try decoder.container(keyedBy: CodingKeys.self)
            id = try fields.decode(String.self, forKey: .id)
            name = try fields.decode(String.self, forKey: .name)
            ttlMs = try fields.decode(Int64.self, forKey: .ttlMs)
            connectionRef = fields.contains(.connectionRef) ? try fields.decode(String.self, forKey: .connectionRef) : nil
        }
    }

    let id: String
    let name: String
    let ttlMs: Int64
    let connectionRef: ConnectionRef?
    private let receiptDeadline: ContinuousClock.Instant

    init?(_ value: String, state: String?) {
        guard let notice = try? JSONDecoder().decode(Notice.self, from: Data(value.utf8)),
              notice.id == state, notice.id.utf8.count == 32,
              notice.id.utf8.allSatisfy({ (48...57).contains($0) || (97...102).contains($0) }),
              !notice.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
              notice.name.count <= PhoneSocketHeaders.deviceNameMaxChars,
              notice.name.rangeOfCharacter(from: .controlCharacters.union(.newlines)) == nil else {
            return nil
        }
        id = notice.id
        name = notice.name
        ttlMs = notice.ttlMs
        if let raw = notice.connectionRef {
            guard let parsed = try? ConnectionRef.parse(raw) else { return nil }
            connectionRef = parsed
        } else {
            connectionRef = nil
        }
        receiptDeadline = .now + .milliseconds(DeviceSetsConstants.receiptTimeoutMs)
    }

    var isCurrent: Bool {
        ContinuousClock.now < receiptDeadline && (1...DeviceSetsConstants.approvalTimeoutMs).contains(ttlMs)
    }
}
