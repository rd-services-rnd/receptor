public enum SetupPrompt {
    public static let helpMeChoose = "Help me set up Receptor. Ask what I need, then suggest up to three things."

    public static func build(
        question: SetupQuestion?,
        shared: [IosAbility],
        example: (IosAbility) -> String
    ) -> String {
        if let question, shared.contains(question.ability) {
            return question.prompt
        }
        return shared.first.map(example) ?? helpMeChoose
    }
}
