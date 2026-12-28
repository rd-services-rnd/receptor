import Foundation
import ReceptorProtocol
import Testing
@testable import ReceptorCore

@Suite struct OpenAccessAsksTests {
    private static let order: [IosAbility] = [.contacts, .camera, .location]
    private static let neverAsked: [IosAbility: IosAccess] = [.contacts: .notAsked, .camera: .notAsked, .location: .notAsked]

    private static func buildState(
        isWelcomeFinished: Bool = true,
        pause: OwnerPause = .on,
        abilities: Set<IosAbility> = [.contacts, .camera, .location],
        healthConsent: HealthConsent? = nil
    ) -> OwnerState {
        OwnerState(
            hasFinishedWelcome: isWelcomeFinished,
            pause: pause,
            deviceAbilities: abilities,
            agents: [:],
            healthConsent: healthConsent
        )
    }

    private static func findNext(
        _ asks: OpenAccessAsks = .empty,
        order: [IosAbility] = order,
        state: OwnerState = buildState(),
        isBusy: Bool = false,
        accesses: [IosAbility: IosAccess] = neverAsked
    ) -> IosAbility? {
        asks.findNext(in: order, state: state, isBusy: isBusy, accesses: accesses)
    }

    @Test func theFirstAbilityInTheListThatWasNeverAskedIsNext() {
        #expect(Self.findNext() == .contacts)
        #expect(Self.findNext(accesses: [.contacts: .granted, .camera: .notAsked, .location: .notAsked]) == .camera)
        #expect(Self.findNext(accesses: [.contacts: .denied, .camera: .granted, .location: .limited]) == nil)
    }

    @Test func anAbilityThatIsOffIsNotAsked() {
        #expect(Self.findNext(state: Self.buildState(abilities: [.location])) == .location)
        #expect(Self.findNext(state: Self.buildState(abilities: [])) == nil)
    }

    @Test func nothingIsAskedBeforeTheWelcomeWhilePausedOrWhileBusy() {
        #expect(Self.findNext(state: Self.buildState(isWelcomeFinished: false)) == nil)
        #expect(Self.findNext(state: Self.buildState(pause: .paused(atMs: 1))) == nil)
        #expect(Self.findNext(isBusy: true) == nil)
    }

    @Test func appleHealthIsAskedOnlyWithTheOwnersConsent() {
        let accesses: [IosAbility: IosAccess] = [.health: .notAsked]
        let without = Self.buildState(abilities: [.health])
        let with = Self.buildState(abilities: [.health], healthConsent: HealthConsent(atMs: 1))

        #expect(Self.findNext(order: [.health], state: without, accesses: accesses) == nil)
        #expect(Self.findNext(order: [.health], state: with, accesses: accesses) == .health)
        #expect(Self.findNext(order: [.health], state: with, accesses: [.health: .asked]) == nil)
    }

    @Test func locationIsAskedOnceBecauseAllowOnceEnds() {
        let asked = OpenAccessAsks.empty.adding(.location, verdict: .allowed)

        #expect(Self.findNext(asked, order: [.location]) == nil)
        #expect(Self.findNext(asked.removing([.location]), order: [.location]) == .location)
    }

    @Test func anAnswerIosKeepsIsAskedAgainOnlyAfterIosForgetsIt() {
        let asked = OpenAccessAsks.empty.adding(.contacts, verdict: .refused)

        #expect(Self.findNext(asked, order: [.contacts], accesses: [.contacts: .denied]) == nil)
        #expect(Self.findNext(asked, order: [.contacts], accesses: [.contacts: .notAsked]) == .contacts)
    }

    @Test func aRequestLeftUnansweredIsNotRepeated() {
        #expect(Self.findNext(OpenAccessAsks.empty.adding(.contacts, verdict: .notAnswered), order: [.contacts]) == nil)
    }

    @Test func theStoredFormStaysTheSameAndReadsBack() throws {
        let asks = OpenAccessAsks(asked: [.location, .contacts])
        let stored = #"{"content":{"askedKeys":["contacts","location"]},"version":1}"#

        #expect(try String(decoding: VersionedFile.build(asks), as: UTF8.self) == stored)
        #expect(try VersionedFile.parse(Data(stored.utf8), as: OpenAccessAsks.self) == asks)
    }

    @Test(arguments: IosAccess.allCases)
    func onlyDeniedAndRestrictedAreARefusal(access: IosAccess) {
        let expected: IosAccessVerdict = switch access {
        case .notAsked: .notAnswered
        case .denied, .restricted: .refused
        case .granted, .limited, .writeOnly, .asked, .notOnDevice: .allowed
        }
        #expect(IosAccessVerdict.decide(access) == expected)
    }
}
