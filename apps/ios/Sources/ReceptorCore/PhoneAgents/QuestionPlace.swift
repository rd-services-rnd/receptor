import Foundation
import ReceptorProtocol

public enum QuestionPlace: Equatable, Hashable, Sendable {
    case model(String)
    case named(String)
    case handle(model: String, device: String)

    public var phrase: String {
        switch self {
        case .model(let model): "my \(model)"
        case .named(let name): "the phone called ‘\(name)’"
        case .handle(let model, let device): "my \(model) (\(device))"
        }
    }

    public var label: String {
        switch self {
        case .model(let model): "On my \(model)"
        case .named(let name): "On “\(name)”"
        case .handle(let model, let device): "On \(model) (\(device))"
        }
    }

    public static func find(in agents: [PhoneAgent], app: ConnectApp, model: String) -> QuestionPlace? {
        let agent = agents.first { agent in
            agent.appHost != nil && agent.appHost == app.host && agent.state == .signedIn
                && agent.activePhones.contains(where: \.isThisPhone)
        }
        guard let phones = agent?.activePhones, phones.count > 1,
              let mine = phones.first(where: \.isThisPhone) else {
            return nil
        }
        let sharesItsName = phones.contains { $0.device != mine.device && $0.name.caseInsensitiveCompare(mine.name) == .orderedSame }
        if sharesItsName {
            return .handle(model: model, device: mine.device)
        }
        return mine.name.caseInsensitiveCompare(model) == .orderedSame ? .model(model) : .named(RequestText.toVisibleLine(mine.name))
    }
}
