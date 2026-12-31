import Foundation
import ReceptorProtocol

public struct AddPhoneText: Sendable {
    public struct Row: Equatable, Sendable {
        public let title: String
        public let detail: String?
    }

    private static let modelWords: Set<String> = ["iphone", "ipad", "pixel", "galaxy", "samsung", "tablet", "phone"]

    public let app: String
    public let model: String

    public init(app: ConnectApp, model: String) {
        self.app = app.label
        self.model = model
    }

    public func buildHeading(_ choice: AddPhoneChoice) -> String {
        guard let first = choice.others.first else {
            return "\(app) is connected"
        }
        guard choice.others.count == 1 else {
            return choice.isReplaceFirst
                ? "Have you used \(app) with this \(model) before?"
                : "\(app) already uses \(choice.others.count) phones"
        }
        if choice.isReplaceFirst {
            return isThisModel(first) ? "Is this the same \(model)?" : "Is this the same phone?"
        }
        return isThisModel(first) ? "\(app) is already connected" : "\(app) already uses \(Self.buildOwned(first))"
    }

    public func buildLinked(_ phone: AgentPhone) -> String {
        "\(Self.buildName(phone)) linked to \(app)"
    }

    public func buildLine(_ choice: AddPhoneChoice) -> String? {
        choice.isReplaceFirst && choice.onlyOther == nil ? "If you reset it or reinstalled Receptor, choose its old connection." : nil
    }

    public func buildAdd(_ choice: AddPhoneChoice) -> Row {
        let title = choice.isReplaceFirst ? "This is another phone" : "Add this \(model)"
        return switch choice.others.count {
        case 0: Row(title: title, detail: "Use \(app) with this \(model)")
        case 1: Row(title: title, detail: "Keep both phones connected")
        default: Row(title: title, detail: "Keep your other phones connected")
        }
    }

    public func buildReplace(_ choice: AddPhoneChoice, lastSeen: String) -> Row? {
        guard let first = choice.others.first else {
            return nil
        }
        guard choice.others.count == 1 else {
            return choice.offersAList ? Row(title: "Replace a phone", detail: nil) : nil
        }
        if choice.isReplaceFirst {
            return Row(title: "Replace the old connection", detail: "If you reset this phone or reinstalled Receptor")
        }
        return isThisModel(first)
            ? Row(title: "Replace the old connection", detail: "\(Self.buildName(first)). \(lastSeen)")
            : Row(title: "Replace \(Self.buildOwned(first))", detail: lastSeen)
    }

    public func buildPick(_ phone: AgentPhone, among phones: [AgentPhone], lastSeen: String) -> Row {
        let isShared = phones.contains { $0.device != phone.device && $0.name.caseInsensitiveCompare(phone.name) == .orderedSame }
        return Row(title: Self.buildName(phone), detail: isShared ? "\(phone.device). \(lastSeen)" : lastSeen)
    }

    public func buildNotice(_ outcome: PhoneAdditionOutcome) -> String? {
        switch outcome {
        case .added, .cancelled, .unsupported: nil
        case .lost, .refused(.offline): "We couldn’t reach Receptor. Check your connection, then try again."
        case .refused(let refusal): buildNotice(refusal)
        }
    }

    private func buildNotice(_ refusal: PhoneAgentsRefusal) -> String? {
        switch refusal {
        case .unknownDevice: "That phone isn’t connected any more. Choose again."
        case .full: "\(app) can’t use any more phones. Replace one, or remove one in Agents."
        case .updateNeeded: "Update Receptor on this \(model), then try again."
        case .tryLater: "\(app) couldn’t be connected just now. Try again in a moment."
        case .expired: "That took too long. Choose again."
        case .notApproved: "\(app) couldn’t be connected. Try again."
        case .notLinked, .agentGone, .signedOut, .alreadyAdded, .offline: nil
        }
    }

    private func isThisModel(_ phone: AgentPhone) -> Bool {
        phone.name.caseInsensitiveCompare(model) == .orderedSame
    }

    static func buildName(_ phone: AgentPhone) -> String {
        let name = RequestText.toVisibleLine(phone.name)
        return isModelName(name) ? name : "“\(name)”"
    }

    private static func buildOwned(_ phone: AgentPhone) -> String {
        isModelName(phone.name) ? "your \(buildName(phone))" : buildName(phone)
    }

    private static func isModelName(_ name: String) -> Bool {
        name.split(separator: " ").first.map { modelWords.contains($0.lowercased()) } == true
    }
}
