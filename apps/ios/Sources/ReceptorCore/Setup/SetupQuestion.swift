public struct SetupQuestion: Hashable, Sendable, Identifiable {
    public enum Scene: Sendable {
        case calendar
        case pets
        case steps
    }

    public let id: String
    public let ability: IosAbility
    public let text: String
    public let startLabel: String
    public let askLabel: String
    public let prompt: String
    public let scene: Scene
    let reads: String

    public static let all = [
        SetupQuestion(
            id: "calendar-this-month", ability: .calendar, text: "What’s on my calendar this month?",
            startLabel: "Start with my calendar", askLabel: "Ask your calendar question",
            prompt: "Use Receptor to tell me what’s on my calendar this month. If the month is nearly over, include next month.",
            scene: .calendar,
            reads: "read your calendars"
        ),
        SetupQuestion(
            id: "recent-cats-dogs", ability: .photos, text: "Find recent photos of cats or dogs in my gallery",
            startLabel: "Start with photos", askLabel: "Ask your photo question",
            prompt: "Use Receptor to find recent photos of cats or dogs in my gallery.",
            scene: .pets,
            reads: "look at the photos you allow"
        ),
        SetupQuestion(
            id: "recent-steps", ability: .motion, text: "Have I been hitting 10k steps on average recently?",
            startLabel: "Start with steps", askLabel: "Ask your steps question",
            prompt: "Use Receptor to check whether I’ve been averaging 10,000 steps a day recently.",
            scene: .steps,
            reads: "read your steps and motion data"
        ),
    ]

    public func buildSharing(agentName: String, isReadOnly: Bool) -> String {
        let line = "\(agentName) can \(reads)."
        return isReadOnly ? "\(line) It can’t change them." : line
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
