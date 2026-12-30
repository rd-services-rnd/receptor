public struct AddPhoneAsk: Equatable, Sendable {
    public struct Replacing: Equatable, Sendable {
        public let phone: String
        public let line: String
    }

    public let app: ConnectApp
    public let title: String
    public let replacing: Replacing?
    public let verb: String

    public init(_ choice: AddPhoneChoice, replacing phone: AgentPhone?, model: String, lastSeen: String?) {
        app = choice.app
        guard let phone else {
            title = "Add this \(model)?"
            replacing = nil
            verb = "Add"
            return
        }
        let row = AddPhoneText(app: choice.app, model: model).buildPick(phone, among: choice.others, lastSeen: lastSeen ?? "")
        title = "Replace the old connection?"
        replacing = Replacing(
            phone: [row.title, row.detail].compactMap(\.self).filter { !$0.isEmpty }.joined(separator: " · "),
            line: "\(choice.app.label) will use this \(model) instead. Your other AI apps won’t change."
        )
        verb = "Replace"
    }
}
