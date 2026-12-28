import ReceptorProtocol
import Testing
@testable import ReceptorCore

struct IosAccessTests {
    @Test(arguments: IosAccess.allCases)
    func onlyFullAccessAllowsAChange(access: IosAccess) {
        #expect(access.canChange == (access == .granted))
        #expect(access.canRead == [.granted, .limited, .asked].contains(access))
    }

    @Test func limitedContactsSaysWhatAChangeNeeds() {
        let failure = IosAccess.limited.buildFailure(.contacts, ownerName: "Alex")
        #expect(failure.refusal == .unavailable)
        #expect(failure.message == "iOS shares only some Contacts with Receptor. Changes need full access.")
        #expect(failure.hint == "Alex can allow it in the Settings app, under Apps, Receptor.")
    }

    @Test func deniedSaysWhereToAllowIt() {
        let failure = IosAccess.denied.buildFailure(.calendar, ownerName: "Alex")
        #expect(failure.message == "iOS hasn't given Receptor access to Calendar.")
        #expect(failure.refusal == .unavailable)
    }

    @Test
    func theOwnersAnswerCountsWhileIosStillSaysNotAsked() {
        #expect(IosAccess.notAsked.settle(isAllowed: true) == .granted)
        #expect(IosAccess.notAsked.settle(isAllowed: false) == .denied)
        #expect(IosAccess.notAsked.settle(isAllowed: nil) == .notAsked)
    }

    @Test(arguments: IosAccess.allCases.filter { $0 != .notAsked })
    func whatIosSaysWinsOverAnEarlierAnswer(status: IosAccess) {
        #expect(status.settle(isAllowed: true) == status)
        #expect(status.settle(isAllowed: false) == status)
    }

    @Test(arguments: IosAccess.allCases)
    func onlyARefusalCountsAsAccessOff(status: IosAccess) {
        #expect(IosAccess.listRefused(among: [.location], findAccess: { _ in status }) == (status == .denied ? [.location] : []))
    }

    @Test func appleHealthNeverCountsAsAccessOff() {
        #expect(IosAccess.listRefused(among: [.contacts, .health, .location], findAccess: { _ in .denied }) == [.contacts, .location])
        #expect(IosAccess.listRefused(among: [.contacts], findAccess: { _ in nil }).isEmpty)
    }
}
