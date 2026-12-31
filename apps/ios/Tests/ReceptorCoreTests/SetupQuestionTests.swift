import Foundation
import Testing
@testable import ReceptorCore

@Suite struct SetupQuestionTests {
    @Test func theQuestionsComeInTheOrderTheyAreShown() {
        #expect(SetupQuestion.all.map(\.text) == [
            "What’s on my calendar this month?", "Find recent photos of cats or dogs in my gallery",
            "Have I been hitting 10k steps on average recently?",
        ])
        #expect(SetupQuestion.all.map { SetupQuestion.buildAskLabel($0, agentName: nil) } == [
            "Ask your calendar question", "Ask your photo question", "Ask your steps question",
        ])
        #expect(SetupQuestion.buildAskLabel(SetupQuestion.all.first, agentName: "Claude") == "Ask Claude your calendar question")
        #expect(SetupQuestion.buildAskLabel(nil, agentName: nil) == "Ask your first question")
        #expect(SetupQuestion.buildAskLabel(nil, agentName: "Claude") == "Ask Claude your first question")
        #expect(SetupQuestion.all.map(\.ability) == [.calendar, .photos, .motion])
        #expect(SetupQuestion.all.map(\.scene) == [.calendar, .pets, .steps])
        #expect(SetupQuestion.all.map { $0.buildPrompt(on: .model("iPhone")) } == [
            "Use Receptor to check the calendar on my iPhone. What’s on this month? If the month is nearly over, include next month.",
            "Use Receptor to find recent photos of cats or dogs on my iPhone.",
            "Use Receptor to check my step counts on my iPhone. Have I been averaging 10,000 steps a day recently?",
        ])
    }

    @Test func eachQuestionSaysWhatItsAbilityLetsTheAppDo() {
        #expect(SetupQuestion.all.map { $0.buildSharing(agentName: "Claude") } == [
            "Claude can read your calendars.",
            "Claude can look at the photos you allow.",
            "Claude can read your steps and motion data.",
        ])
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
            SetupPrompt.build(question: question, shared: shared, on: .model("iPad")) { "Try \($0.key)" }
        }
        #expect(build([.contacts, question.ability]) == question.buildPrompt(on: .model("iPad")))
        #expect(build([.contacts]) == "Use Receptor on my iPad. Try contacts")
        #expect(build([]).hasPrefix("Help me set up Receptor on my iPad."))
    }

    @Test func withNoQuestionAndNothingSharedTheAppHelpsChoose() {
        #expect(SetupPrompt.build(question: nil, shared: [], on: .model("iPhone")) { $0.key }
            == "Help me set up Receptor on my iPhone. Ask what I’d like help with, then suggest up to three things I could turn on.")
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
            == "Your iPhone will ask for Full Access, because reading needs it. Claude can’t change anything.")
        #expect(build(isReadOnly: false)
            == "Your iPhone will ask for Full Access, because reading needs it. Claude gets only what you allow here.")
    }
}
