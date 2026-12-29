public struct SetupQuestion: Equatable, Sendable, Identifiable {
    public enum Example: Equatable, Sendable {
        case pictures
        case figure(String, detail: String)
        case lines([String])
    }

    public let id: String
    public let ability: IosAbility
    public let text: String
    public let startLabel: String
    public let prompt: String
    public let example: Example

    public static let all = [
        SetupQuestion(
            id: "calendar-this-month", ability: .calendar, text: "What’s on my calendar this month?",
            startLabel: "Start with my calendar",
            prompt: "Use Receptor to tell me what’s on my calendar this month. If the month is nearly over, include next month.",
            example: .lines(["Fri 4  Dentist", "Sat 12  Beach picnic", "Mon 21  Flight home"])
        ),
        SetupQuestion(
            id: "recent-cats-dogs", ability: .photos, text: "Find recent photos of cats or dogs in my gallery",
            startLabel: "Start with photos",
            prompt: "Use Receptor to find recent photos of cats or dogs in my gallery.", example: .pictures
        ),
        SetupQuestion(
            id: "recent-steps", ability: .motion, text: "Have I been hitting 10k steps on average recently?",
            startLabel: "Start with steps",
            prompt: "Use Receptor to check whether I’ve been averaging 10,000 steps a day recently.",
            example: .figure("9,240", detail: "steps a day on average")
        ),
    ]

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
