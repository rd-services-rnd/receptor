public enum SetupPrompt {
    public static func build(
        question: SetupQuestion?,
        shared: [IosAbility],
        on place: QuestionPlace,
        example: (IosAbility) -> String
    ) -> String {
        if let asked = findAnswerable(question, shared: shared) {
            return asked.buildPrompt(on: place)
        }
        if let ability = shared.first {
            return "Use Receptor on \(place.phrase). \(example(ability))"
        }
        return """
            Help me set up Receptor on \(place.phrase). Ask what I’d like help with, then suggest up to three things I could turn on.
            """
    }

    public static func findAnswerable(_ question: SetupQuestion?, shared: [IosAbility]) -> SetupQuestion? {
        question.flatMap { shared.contains($0.ability) ? $0 : nil }
    }
}
