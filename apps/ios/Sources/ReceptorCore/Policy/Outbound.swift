import Foundation

public enum Outbound: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case texts = "texts"
    case calls = "calls"
    case answers = "answers"
    case shares = "shares"
    case webhooks = "webhooks"

    public var key: String {
        rawValue
    }

    public var noun: String {
        switch self {
        case .texts: "texts"
        case .calls: "calls"
        case .answers: "answers"
        case .shares: "shared files"
        case .webhooks: "trigger events"
        }
    }

    public var label: String {
        switch self {
        case .texts: "Texts to People"
        case .calls: "Calls to People"
        case .answers: "Answers to notifications"
        case .shares: "Files shared by link"
        case .webhooks: "Triggers that send events out"
        }
    }

    public var unaskedAction: String {
        switch self {
        case .texts: "sends texts"
        case .calls: "makes calls"
        case .answers: "replies to notifications"
        case .shares: "shares files"
        case .webhooks: "sends events out by trigger"
        }
    }

    public static func find(_ key: String?) -> Outbound? {
        key.flatMap(Outbound.init(rawValue:))
    }
}
