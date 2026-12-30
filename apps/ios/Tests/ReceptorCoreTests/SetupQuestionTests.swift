import Foundation
import Testing
@testable import ReceptorCore

@Suite struct SetupQuestionTests {
    @Test func theQuestionsComeInTheOrderTheyAreShown() {
        #expect(SetupQuestion.all.map(\.text) == [
            "What’s on my calendar this month?", "Find recent photos of cats or dogs in my gallery",
            "Have I been hitting 10k steps on average recently?",
        ])
        #expect(SetupQuestion.all.map(\.askLabel) == ["Ask your calendar question", "Ask your photo question", "Ask your steps question"])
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

    @Test(arguments: [
        #"{"content":{"isStarted":true,"questionId":"calendar-this-month","app":"claude"},"version":1}"#,
        #"{"content":{"isStarted":true},"version":1}"#
    ])
    func anUpdateDropsAnEarlierBuildsQuestionOnlyOnceSetUpIsOver(stored: String) throws {
        let earlier = try VersionedFile.parse(Data(stored.utf8), as: SetupProgress.self)

        #expect(earlier.upgrading(isSetUp: true) == .empty)

        let kept = try Self.restore(earlier.upgrading(isSetUp: false))
        #expect(kept.isStarted)
        #expect(kept.question == earlier.question)
        #expect(kept.app == earlier.app)
        #expect(kept.upgrading(isSetUp: true) == kept)
    }

    @Test func anUpdateLeavesAQuestionFromThisBuildAndAnEmptyFileAlone() throws {
        let progress = try Self.restore(.start(SetupQuestion.all.first))
        #expect(progress.upgrading(isSetUp: true) == progress)
        #expect(try Self.restore(.empty).upgrading(isSetUp: true) == .empty)
    }

    @Test func aQuestionThisBuildDoesNotKnowIsNoQuestion() throws {
        let stored = Data(#"{"content":{"isStarted":true,"questionId":"gone"},"version":1}"#.utf8)
        let progress = try VersionedFile.parse(stored, as: SetupProgress.self)
        #expect(progress.isStarted)
        #expect(progress.question == nil)
    }
}
