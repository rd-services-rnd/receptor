import ReceptorCore

@MainActor
enum HealthCopy {
    struct Point: Identifiable {
        let symbolName: String
        let title: String
        let text: String

        var id: String { title }
    }

    static let consentTitle = "Use Apple Health with your AI"
    static let consentIntro = "See your trends in Receptor, and let an AI service you connect answer your health and fitness questions."
    static let accept = "Agree"
    static let decline = "Not now"
    static let care = "AI answers can be wrong. Ask a doctor before you make a medical decision."
    static let afterConsent = "Next, iOS asks which types to share."
    static let afterConsentAtWelcome = "iOS then asks which types to share."

    static var points: [Point] {
        [
            Point(
                symbolName: "list.bullet",
                title: "What agents can read",
                text: "Steps, distance, floors, active and total energy, workouts, sleep, heart rate, resting heart rate, "
                    + "heart rate variability, VO2 max, blood pressure, blood glucose, blood oxygen, breathing rate, body temperature, "
                    + "speed, power, weight, height, body fat, nutrition and water."
            ),
            Point(
                symbolName: "arrow.up.forward",
                title: "Where it goes",
                text: "When an agent you choose asks, Receptor sends the data to its AI service, such as Claude or ChatGPT. "
                    + "The service uses it to answer you. Its own privacy policy applies."
            ),
            Point(
                symbolName: "lock",
                title: "What Receptor does with it",
                text: "Your data passes through Receptor’s server, which doesn’t store it. Receptor never uses it for ads. "
                    + "If an agent asks for a file, it stays on this \(DeviceWord.noun), out of backups. "
                    + "Receptor deletes it the next time it runs after a day."
            ),
            Point(
                symbolName: "hand.raised",
                title: "Adding and deleting",
                text: "Agents can ask to add weight, body fat, workouts and nutrition, or delete what they added. "
                    + "You approve every request."
            ),
            Point(
                symbolName: "arrow.uturn.backward",
                title: "Changing your mind",
                text: "Turn Apple Health off in Receptor at any time. Data already sent stays with the AI service."
            ),
        ]
    }

    static var unavailable: String {
        "This \(DeviceWord.noun) has no Apple Health."
    }

    static let pageTitle = "Health"
    static let weekTitle = "This week"
    static let dashedLine = "The dashed line is the average."
    static let methodTitle = "How the average is worked out"
    static let reading = "Reading Apple Health"
    static let nothingToShow = "Nothing to show for these days."
    static let nothingToShowReason = "There is no data, or iOS isn’t sharing it with Receptor. iOS doesn’t say which."
    static let readFailed = "Receptor couldn’t read Apple Health. Try again in a moment."
    static let off = "Apple Health is off"
    static let turnOn = "To see your averages and trends, turn it on in Shared abilities."

    static let onFooter = "Turn this on to see what is shared before you agree."
    static let offFooter = "Turning this off stops every agent and withdraws your agreement."
    static let agentsFooter = "Choose which agents can use Apple Health."
    static let typesFooter = "To change which types Receptor can use, open Settings, then Privacy & Security, Health, Receptor."
}
