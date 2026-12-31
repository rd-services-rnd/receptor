import ReceptorProtocol
import Testing
@testable import ReceptorCore

@Suite struct AddPhoneStepTests {
    private typealias Fixture = PhoneAgentsFixture
    private static let mine = Fixture.buildPhone("iphone", name: "iPhone", isThis: true)
    private static let pixel = Fixture.buildPhone("pixel", name: "Pixel")
    private static let old = Fixture.buildPhone("iphone", name: "iPhone", mayBeReplaced: true)

    private static func decide(_ agents: [PhoneAgent], app: ConnectApp = .claude) -> AddPhoneStep {
        .decide(.done(agents), app: app)
    }

    @Test func anAppIsFoundByItsAddressAndNeverByItsName() {
        #expect(Self.decide([Fixture.buildAgent([Self.mine])]) == .isHere)
        #expect(Self.decide([Fixture.buildAgent([Self.mine])], app: .chatGpt) == .notAdded)
        #expect(Self.decide([Fixture.buildAgent([Self.mine], host: nil)]) == .notAdded)
        #expect(Self.decide([Fixture.buildAgent([Self.mine], host: "claude.ai.example")]) == .notAdded)
        #expect(Self.decide([Fixture.buildAgent([Self.mine], host: nil)], app: .other) == .notAdded)
    }

    @Test func aPhoneThatIsSignedOutOfTheAppCanAddItselfAgain() {
        let signedOut = Fixture.buildPhone("iphone", isThis: true, isSignedOut: true)
        #expect(Self.decide([Fixture.buildAgent([signedOut, Self.pixel])]) == .choose(Fixture.buildChoice([Self.pixel])))
        #expect(Self.decide([Fixture.buildAgent([signedOut])]) == .choose(Fixture.buildChoice([])))
    }

    @Test func onlyASignedOutAppIsConnectedAgain() {
        let ended = Fixture.buildAgent([Self.pixel], id: "ended", state: .signedOut)
        #expect(Self.decide([ended]) == .connectAgain)
        #expect(Self.decide([ended, Fixture.buildAgent([Self.pixel])]) == .choose(Fixture.buildChoice([Self.pixel])))
    }

    @Test func twoLiveConnectionsAreNeverGuessedBetween() {
        let agents = [Fixture.buildAgent([Self.pixel], id: "one"), Fixture.buildAgent([Self.old], id: "two")]
        #expect(Self.decide(agents) == .unclear)
        #expect(Self.decide(agents + [Fixture.buildAgent([Self.mine], id: "three")]) == .isHere)
    }

    @Test func aFailedCheckIsNeverTakenForNoConnection() {
        #expect(AddPhoneStep.decide(.lost, app: .claude) == .failed)
        #expect(AddPhoneStep.decide(.refused(.tryLater), app: .claude) == .failed)
        #expect(AddPhoneStep.decide(.unsupported, app: .claude) == .unsupported)
    }

    @Test func thePhoneThatMayBeThisOneComesFirstAndTheRestKeepTheirOrder() {
        let tablet = Fixture.buildPhone("tablet")
        let choice = Fixture.buildChoice([Self.pixel, Self.old, tablet])
        #expect(choice.others.map(\.device) == ["iphone", "pixel", "tablet"])
        #expect(choice.isReplaceFirst)
        #expect(!Fixture.buildChoice([Self.pixel, tablet]).isReplaceFirst)
    }

    @Test func theQuestionNamesThisPhoneOnlyWhenTheAppHasSeveral() {
        func find(_ phones: [AgentPhone]) -> QuestionPlace? {
            .find(in: [Fixture.buildAgent(phones)], app: .claude, model: "iPhone")
        }
        #expect(find([Self.mine]) == nil)
        #expect(find([Self.mine, Fixture.buildPhone("pixel", isSignedOut: true)]) == nil)
        #expect(find([Self.mine, Self.pixel]) == .model("iPhone"))
        #expect(find([Fixture.buildPhone("work", name: "Work phone", isThis: true), Self.pixel]) == .named("Work phone"))
        #expect(find([Fixture.buildPhone("iphone-2", name: "iPhone", isThis: true), Self.old]) == .handle(model: "iPhone", device: "iphone-2"))
        #expect(find([Self.pixel, Self.old]) == nil)
        #expect(QuestionPlace.find(in: [Fixture.buildAgent([Self.mine, Self.pixel])], app: .other, model: "iPhone") == nil)
    }

    @Test func eachPlaceReadsAsPartOfAQuestion() {
        #expect(QuestionPlace.model("iPhone").phrase == "my iPhone")
        #expect(QuestionPlace.named("Work phone").phrase == "the phone called ‘Work phone’")
        #expect(QuestionPlace.handle(model: "iPhone", device: "iphone-2").phrase == "my iPhone (iphone-2)")
    }
}

@Suite struct AddPhoneTextTests {
    private typealias Fixture = PhoneAgentsFixture
    private static let seen = "Last seen 12 December at 18:42"
    private static let pixel = Fixture.buildPhone("pixel", name: "Pixel")
    private static let text = AddPhoneText(app: .claude, model: "iPhone")

    private static func read(_ others: [AgentPhone]) -> [String?] {
        let choice = Fixture.buildChoice(others)
        let add = text.buildAdd(choice)
        let replace = text.buildReplace(choice, lastSeen: seen)
        return [text.buildHeading(choice), add.title, add.detail, replace?.title, replace?.detail]
    }

    @Test func aPossibleReinstallAsksWhetherItIsTheSamePhone() {
        #expect(Self.read([Fixture.buildPhone("iphone", name: "iPhone", mayBeReplaced: true)]) == [
            "Is this the same iPhone?", "This is another phone", "Keep both phones connected",
            "Replace the old connection", "If you reset this phone or reinstalled Receptor",
        ])
        #expect(Self.read([Fixture.buildPhone("work", name: "Work phone", mayBeReplaced: true)]).first == "Is this the same phone?")
        #expect(Self.text.buildLinked(Fixture.buildPhone("work", name: "Work phone")) == "“Work phone” linked to Claude")
        #expect(Self.text.buildLinked(Self.pixel) == "Pixel linked to Claude")
    }

    @Test func anotherPhoneIsNamed() {
        #expect(Self.read([Self.pixel]) == [
            "Claude already uses your Pixel", "Add this iPhone", "Keep both phones connected", "Replace your Pixel", Self.seen,
        ])
        #expect(Self.read([Fixture.buildPhone("work", name: "Work phone")]).first == "Claude already uses “Work phone”")
        #expect(Self.read([Fixture.buildPhone("iphone", name: "iPhone")]) == [
            "Claude is already connected", "Add this iPhone", "Keep both phones connected",
            "Replace the old connection", "iPhone. \(Self.seen)",
        ])
    }

    @Test func oneOfSeveralPhonesThatMayBeThisOneIsAskedAbout() {
        let old = Fixture.buildPhone("iphone", name: "iPhone", mayBeReplaced: true)
        let older = Fixture.buildPhone("iphone-2", name: "iPhone", mayBeReplaced: true)
        let choice = Fixture.buildChoice([Self.pixel, old, older])
        #expect(Self.read([Self.pixel, old, older]) == [
            "Have you used Claude with this iPhone before?", "This is another phone", "Keep your other phones connected", nil, nil,
        ])
        #expect(Self.text.buildLine(choice) == "If you reset it or reinstalled Receptor, choose its old connection.")
        #expect(choice.possiblyThisPhone == [old, older])
        #expect(!choice.offersAList)
        #expect(Self.text.buildLine(Fixture.buildChoice([old])) == nil)
        #expect(Self.text.buildLine(Fixture.buildChoice([Self.pixel, Fixture.buildPhone("iphone", name: "iPhone")])) == nil)
    }

    @Test func aPhoneOfTheSameModelIsNeverTakenForThisOneByItsNameAlone() {
        let twins = [Fixture.buildPhone("iphone", name: "iPhone"), Fixture.buildPhone("iphone-2", name: "iPhone")]
        #expect(!Fixture.buildChoice(twins).isReplaceFirst)
        #expect(Fixture.buildChoice(twins).offersAList)
    }

    @Test func severalPhonesAreCountedAndPickedFromAList() {
        let twins = [Fixture.buildPhone("iphone", name: "iPhone"), Fixture.buildPhone("iphone-2", name: "iPhone")]
        #expect(Self.read(twins) == [
            "Claude already uses 2 phones", "Add this iPhone", "Keep your other phones connected",
            "Replace a phone", nil,
        ])
        #expect(twins.map { Self.text.buildPick($0, among: twins, lastSeen: Self.seen) } == [
            .init(title: "iPhone", detail: "iphone. \(Self.seen)"), .init(title: "iPhone", detail: "iphone-2. \(Self.seen)"),
        ])
        #expect(Self.text.buildPick(Self.pixel, among: twins + [Self.pixel], lastSeen: Self.seen) == .init(title: "Pixel", detail: Self.seen))
    }

    @Test func aConnectionWaitingForAPhoneOffersOnlyAdding() {
        #expect(Self.read([]) == ["Claude is connected", "Add this iPhone", "Use Claude with this iPhone", nil, nil])
    }

    @Test func theApprovalSaysWhatReplacingEnds() {
        let old = Fixture.buildPhone("iphone", name: "iPhone", mayBeReplaced: true)
        func build(_ others: [AgentPhone], replacing phone: AgentPhone?) -> AddPhoneAsk {
            AddPhoneAsk(Fixture.buildChoice(others), replacing: phone, model: "iPhone", lastSeen: phone.map { _ in Self.seen })
        }
        #expect(build([Self.pixel], replacing: nil).title == "Add this iPhone?")
        #expect(build([Self.pixel], replacing: nil).replacing == nil)
        #expect(build([Self.pixel], replacing: nil).verb == "Add")
        let replacing = build([old, Self.pixel], replacing: old)
        #expect(replacing.title == "Replace the old connection?")
        #expect(replacing.replacing?.phone == "iPhone · \(Self.seen)")
        #expect(replacing.replacing?.line == "Claude will use this iPhone instead. Your other AI apps won’t change.")
        let twin = Fixture.buildPhone("iphone-2", name: "iPhone")
        #expect(build([old, twin], replacing: twin).replacing?.phone == "iPhone · iphone-2. \(Self.seen)")
        #expect(build([Self.pixel], replacing: Self.pixel).verb == "Replace")
    }

    @Test(arguments: PhoneAgentsRefusal.allCases)
    func aRefusalSaysWhatToDoUnlessTheNextPageAlreadyDoes(refusal: PhoneAgentsRefusal) {
        let notice = Self.text.buildNotice(.refused(refusal))
        #expect((notice == nil) == [.notLinked, .agentGone, .signedOut, .alreadyAdded].contains(refusal))
        #expect(notice?.contains("—") != true)
    }
}
