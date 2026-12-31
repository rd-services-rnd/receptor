public struct SetupQuestion: Hashable, Sendable, Identifiable {
    public enum Scene: Sendable {
        case calendar
        case pets
        case steps
    }

    public let id: String
    public let ability: IosAbility
    public let text: String
    public let scene: Scene
    let topic: String
    let reads: String
    private let promptAroundPlace: [String]

    public static let all = [
        SetupQuestion(
            id: "calendar-this-month", ability: .calendar, text: "What’s on my calendar this month?",
            scene: .calendar,
            topic: "calendar question",
            reads: "read your calendars",
            promptAroundPlace: [
                "Use Receptor to check the calendar on ", ". What’s on this month? If the month is nearly over, include next month.",
            ]
        ),
        SetupQuestion(
            id: "recent-cats-dogs", ability: .photos, text: "Find recent photos of cats or dogs in my gallery",
            scene: .pets,
            topic: "photo question",
            reads: "look at the photos you allow",
            promptAroundPlace: ["Use Receptor to find recent photos of cats or dogs on ", "."]
        ),
        SetupQuestion(
            id: "recent-steps", ability: .motion, text: "Have I been hitting 10k steps on average recently?",
            scene: .steps,
            topic: "steps question",
            reads: "read your steps and motion data",
            promptAroundPlace: ["Use Receptor to check my step counts on ", ". Have I been averaging 10,000 steps a day recently?"]
        ),
    ]

    public func buildPrompt(on place: QuestionPlace) -> String {
        promptAroundPlace.joined(separator: place.phrase)
    }

    public func buildSharing(agentName: String) -> String {
        "\(agentName) can \(reads)."
    }

    public static func buildAskLabel(_ question: SetupQuestion?, agentName: String?) -> String {
        let asked = "your \(question?.topic ?? "first question")"
        return agentName.map { "Ask \($0) \(asked)" } ?? "Ask \(asked)"
    }

    public static func find(id: String?) -> SetupQuestion? {
        all.first { $0.id == id }
    }

    public static func listOffered(isOnDevice: (IosAbility) -> Bool) -> [SetupQuestion] {
        all.filter { isOnDevice($0.ability) }
    }

    public static func find(places offset: Int, from id: String?, in questions: [SetupQuestion]) -> SetupQuestion? {
        guard let index = questions.firstIndex(where: { $0.id == id }), questions.indices.contains(index + offset) else {
            return nil
        }
        return questions[index + offset]
    }
}
