public struct AddPhoneAsk: Equatable, Sendable {
    public let app: ConnectApp
    public let title: String
    public let line: String?
    public let verb: String

    public init(_ choice: AddPhoneChoice, replacing phone: AgentPhone?, model: String) {
        app = choice.app
        guard let phone else {
            title = "Add this \(model)?"
            line = nil
            verb = "Add"
            return
        }
        let name = AddPhoneText.buildName(phone)
        title = phone.mayBeReplaced && choice.onlyOther != nil ? "Replace the old connection?" : "Replace \(name)?"
        line = "\(choice.app.label) will lose access through the previous link to \(name). Your other AI apps won’t change."
        verb = "Replace"
    }
}
