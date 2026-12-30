public enum SetupPrompt {
    public static let helpMeChoose = """
        Help me set up Receptor. Ask what I’d like help with, then suggest up to three things I could turn on.
        """

    public static func build(
        question: SetupQuestion?,
        shared: [IosAbility],
        example: (IosAbility) -> String
    ) -> String {
        findAnswerable(question, shared: shared)?.prompt ?? shared.first.map(example) ?? helpMeChoose
    }

    public static func findAnswerable(_ question: SetupQuestion?, shared: [IosAbility]) -> SetupQuestion? {
        question.flatMap { shared.contains($0.ability) ? $0 : nil }
    }
}
