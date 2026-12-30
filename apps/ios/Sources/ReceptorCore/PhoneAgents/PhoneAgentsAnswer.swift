import Foundation
import ReceptorProtocol

public enum PhoneAgentsAnswer<Value: Sendable>: Sendable {
    case done(Value)
    case refused(PhoneAgentsRefusal)
    case unsupported
    case lost

    func map<Other: Sendable>(_ transform: (Value) -> Other) -> PhoneAgentsAnswer<Other> {
        switch self {
        case .done(let value): .done(transform(value))
        case .refused(let refusal): .refused(refusal)
        case .unsupported: .unsupported
        case .lost: .lost
        }
    }
}

extension PhoneAgentsAnswer: Equatable where Value: Equatable {}

extension PhoneAgentsAnswer where Value: Decodable {
    static func parse(_ response: GatewayHttpResponse) -> PhoneAgentsAnswer {
        let data = Data(response.body.utf8)
        if response.status == 200 {
            return (try? JSONDecoder().decode(Value.self, from: data)).map { .done($0) } ?? .lost
        }
        guard let error = (try? JsonValue.parseData(data))?.objectValue?[PhoneAgentsConstants.refusalField]?.stringValue else {
            return response.status == PhoneAgentsConstants.unsupportedStatus ? .unsupported : .lost
        }
        return PhoneAgentsRefusal(rawValue: error).map { .refused($0) } ?? .lost
    }
}
