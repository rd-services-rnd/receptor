import Testing
@testable import ReceptorCore

struct StorageReadinessTests {
    @Test func aLockedPhoneThatWasUnlockedOnceIsReadyAtOnce() {
        #expect(StorageReadiness.decide(isProtectedDataAvailable: false) { [.readable, .absent] } == .ready)
    }

    @Test func filesThatCannotBeReadYetWaitForTheFirstUnlock() {
        #expect(StorageReadiness.decide(isProtectedDataAvailable: false) { [.absent, .readable, .unreadable] } == .waitsForFirstUnlock)
    }

    @Test func aNewAppHasNoFilesAndIsReady() {
        #expect(StorageReadiness.decide(isProtectedDataAvailable: false) { [.absent, .absent] } == .ready)
        #expect(StorageReadiness.decide(isProtectedDataAvailable: false) { [] } == .ready)
    }

    @Test func aDamagedFileOnAnUnlockedPhoneNeverHoldsUpTheStart() {
        var checks = 0
        let readiness = StorageReadiness.decide(isProtectedDataAvailable: true) {
            checks += 1
            return [.unreadable]
        }
        #expect(readiness == .ready)
        #expect(checks == 0)
    }
}
