package receptor.core.policy

enum class RiskLevel(val word: String, val meaning: String) {
    STANDARD("Standard", "Receptor's defaults."),
    RAISED("Raised", "Agents run their own programs, work in more apps, or send without asking."),
    HIGH("High", "Agents can see or use secrets, or send without asking whatever they have read."),
    SEVERE("Severe", "Agents can change the phone's settings, or sign in to an app with its PIN."),
    HIGHEST("Highest", "Agents can get into the phone, or every app, or change Receptor itself."),
}
