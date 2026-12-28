import Foundation
import Testing
@testable import ReceptorCore

@Suite("Network path change")
struct NetworkPathChangeTests {
    private static let wifi = NetworkPath(isSatisfied: true, interfaceNames: ["en0"])
    private static let cellular = NetworkPath(isSatisfied: true, interfaceNames: ["pdp_ip0"])
    private static let offline = NetworkPath(isSatisfied: false, interfaceNames: [])

    @Test("The first path seen sends nothing")
    func firstPathSendsNothing() {
        #expect(NetworkPathChange.findSignal(previous: nil, current: Self.wifi) == .none)
    }

    @Test("Coming back online asks for a retry")
    func backOnlineRetries() {
        #expect(NetworkPathChange.findSignal(previous: Self.offline, current: Self.wifi) == .retry)
    }

    @Test("Moving to another interface asks for a reconnect")
    func newInterfaceReconnects() {
        #expect(NetworkPathChange.findSignal(previous: Self.wifi, current: Self.cellular) == .reconnect)
    }

    @Test("The same interfaces again, or going offline, send nothing")
    func sameOrOfflineSendsNothing() {
        #expect(NetworkPathChange.findSignal(previous: Self.wifi, current: Self.wifi) == .none)
        #expect(NetworkPathChange.findSignal(previous: Self.wifi, current: Self.offline) == .none)
    }

    @Test("A retry and a reconnect become the wake machine's network signals")
    func signalsBecomeWakeEvents() {
        #expect(NetworkPathChange.toWakeEvent(.none) == nil)
        #expect(NetworkPathChange.toWakeEvent(.retry) == .networkSignal(isReconnect: false))
        #expect(NetworkPathChange.toWakeEvent(.reconnect) == .networkSignal(isReconnect: true))
    }
}
