import Testing
@testable import ReceptorCore

@Suite struct LinkReadingTests {
    private static let host = "p1.example.net"

    private func follow(_ states: [(HostedLinkState, isFromRelay: Bool)], from reading: LinkReading = .unknown) -> LinkReading {
        states.reduce(reading) { LinkReading.decide(after: $0, state: $1.0, isFromRelay: $1.isFromRelay) }
    }

    @Test func anOpenSocketSaysNothingUntilTheRelayDoes() {
        #expect(follow([(.connecting, false), (.asleep(host: Self.host, isLinked: true), false)]) == .unknown)
        #expect(follow([(.asleep(host: Self.host, isLinked: true), true)]) == .linked)
        #expect(follow([(.asleep(host: Self.host, isLinked: false), true)]) == .notLinked)
    }

    @Test func anUnlinkedPhoneStaysUnlinkedUntilTheRelaySaysOtherwise() {
        let dropped: [(HostedLinkState, isFromRelay: Bool)] = [
            (.off, false), (.connecting, false), (.failed(message: "x"), false), (.asleep(host: Self.host, isLinked: false), false),
        ]
        #expect(follow(dropped, from: .notLinked) == .notLinked)
        #expect(follow([(.asleep(host: Self.host, isLinked: true), true)], from: .notLinked) == .linked)
    }

    @Test func aRemovedPhoneHasNoAddress() {
        #expect(follow([(.givenUp, false)], from: .notLinked) == .noAddress)
    }
}
