import Foundation
import Testing
@testable import ReceptorCore

@Suite struct SetupQuestionTests {
    @Test func theQuestionsComeInTheOrderTheyAreShown() {
        #expect(SetupQuestion.all.map(\.text) == [
            "What’s on my calendar this month?", "Find recent photos of cats or dogs in my gallery",
            "Have I been hitting 10k steps on average recently?",
        ])
        #expect(SetupQuestion.all.map(\.startLabel) == ["Start with my calendar", "Start with photos", "Start with steps"])
        #expect(SetupQuestion.all.map(\.askLabel) == ["Ask your calendar question", "Ask your photo question", "Ask your steps question"])
        #expect(SetupQuestion.all.map(\.ability) == [.calendar, .photos, .motion])
        #expect(SetupQuestion.all.map(\.scene) == [.calendar, .pets, .steps])
        #expect(SetupQuestion.all.map(\.prompt) == [
            "Use Receptor to tell me what’s on my calendar this month. If the month is nearly over, include next month.",
            "Use Receptor to find recent photos of cats or dogs in my gallery.",
            "Use Receptor to check whether I’ve been averaging 10,000 steps a day recently.",
        ])
    }

    @Test func eachQuestionSaysWhatItsAbilityLetsTheAppDo() {
        #expect(SetupQuestion.all.map { $0.buildSharing(agentName: "Claude", isReadOnly: true) } == [
            "Claude can read your calendars. It can’t change them.",
            "Claude can look at the photos you allow. It can’t change them.",
            "Claude can read your steps and motion data. It can’t change them.",
        ])
        #expect(SetupQuestion.all.first?.buildSharing(agentName: "Claude", isReadOnly: false) == "Claude can read your calendars.")
    }

    @Test func everyQuestionHasItsOwnStoredId() {
        #expect(SetupQuestion.all.map(\.id) == ["calendar-this-month", "recent-cats-dogs", "recent-steps"])
    }

    @Test func steppingThroughTheQuestionsStopsAtBothEnds() {
        func step(_ places: Int, from id: String?) -> String? {
            SetupQuestion.find(places: places, from: id, in: SetupQuestion.all)?.id
        }
        #expect(step(1, from: "calendar-this-month") == "recent-cats-dogs")
        #expect(step(-1, from: "recent-steps") == "recent-cats-dogs")
        #expect(step(-1, from: "calendar-this-month") == nil)
        #expect(step(1, from: "recent-steps") == nil)
        #expect(step(1, from: nil) == nil)
    }

    @Test func aDeviceThatCannotAnswerAQuestionIsNotOfferedIt() {
        let offered = SetupQuestion.listOffered { $0 != .photos }
        #expect(offered.map(\.id) == ["calendar-this-month", "recent-steps"])
        #expect(SetupQuestion.find(places: 1, from: "calendar-this-month", in: offered)?.id == "recent-steps")
    }

    @Test(arguments: SetupQuestion.all)
    func theChosenQuestionIsAskedOnlyWhenItsAbilityWasShared(question: SetupQuestion) {
        func build(_ shared: [IosAbility]) -> String {
            SetupPrompt.build(question: question, shared: shared) { "Try \($0.key)" }
        }
        #expect(build([.contacts, question.ability]) == question.prompt)
        #expect(build([.contacts]) == "Try contacts")
        #expect(build([]) == SetupPrompt.helpMeChoose)
    }

    @Test func withNoQuestionAndNothingSharedTheAppHelpsChoose() {
        #expect(SetupPrompt.build(question: nil, shared: []) { $0.key }
            == "Help me set up Receptor. Ask what I’d like help with, then suggest up to three things I could turn on.")
    }
}

@Suite struct FullAccessAskTests {
    @Test func onlyCalendarAsksIosForFullAccess() {
        #expect(IosAbility.allCases.filter(FullAccessAsk.isMade) == [.calendar])
    }

    @Test func theNotePromisesReadOnlyOnlyInReadOnly() {
        func build(isReadOnly: Bool) -> String {
            FullAccessAsk.build(agentName: "Claude", isReadOnly: isReadOnly, deviceNoun: "iPhone")
        }
        #expect(build(isReadOnly: true)
            == "Your iPhone will ask for Full Access for Receptor. Claude stays on Read only and can’t change your events.")
        #expect(build(isReadOnly: false)
            == "Your iPhone will ask for Full Access for Receptor. Claude gets only the access you allow in Receptor.")
    }
}

@Suite struct SetupProgressTests {
    private static func restore(_ progress: SetupProgress) throws -> SetupProgress {
        try VersionedFile.parse(VersionedFile.build(progress), as: SetupProgress.self)
    }

    @Test(arguments: SetupQuestion.all)
    func theQuestionAndTheAppSurviveARestart(question: SetupQuestion) throws {
        let restored = try Self.restore(.start(question).choosing(.claude))
        #expect(restored.isStarted)
        #expect(restored.question == question)
        #expect(restored.app == .claude)
    }

    @Test func startingWithoutAQuestionStillCountsAsStarted() throws {
        let restored = try Self.restore(.start(nil))
        #expect(restored.isStarted)
        #expect(restored.question == nil)
    }

    @Test func anAppChosenOutsideSetUpIsNotKept() {
        #expect(SetupProgress.empty.choosing(.claude) == .empty)
    }

    @Test func startingAgainForgetsTheEarlierApp() {
        #expect(SetupProgress.start(SetupQuestion.all.last).app == nil)
    }

    @Test func aQuestionThisBuildDoesNotKnowIsNoQuestion() throws {
        let stored = Data(#"{"content":{"isStarted":true,"questionId":"gone"},"version":1}"#.utf8)
        let progress = try VersionedFile.parse(stored, as: SetupProgress.self)
        #expect(progress.isStarted)
        #expect(progress.question == nil)
    }
}
