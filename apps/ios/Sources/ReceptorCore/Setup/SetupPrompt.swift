public enum SetupPrompt {
    public static func build(
        question: SetupQuestion?,
        shared: [IosAbility],
        device: String,
        example: (IosAbility) -> String
    ) -> String {
        if let asked = findAnswerable(question, shared: shared) {
            return asked.buildPrompt(device: device)
        }
        if let ability = shared.first {
            return "Use Receptor on my \(device). \(example(ability))"
        }
        return """
            Help me set up Receptor on my \(device). Ask what I’d like help with, then suggest up to three things I could turn on.
            """
    }

    public static func findAnswerable(_ question: SetupQuestion?, shared: [IosAbility]) -> SetupQuestion? {
        question.flatMap { shared.contains($0.ability) ? $0 : nil }
    }
}
