import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct LocalHostCheckTests {
    private let check = LocalHostCheck.build(port: 8765, addresses: ["192.168.1.20", "100.101.102.103"])

    @Test func loopbackAndThePhonesOwnAddressesAreAdmitted() {
        #expect(check.admit(peerAddress: "127.0.0.1", host: "127.0.0.1:8765", origin: nil) == .admitted(base: "http://127.0.0.1:8765"))
        #expect(check.admit(peerAddress: "127.0.0.1", host: "localhost:8765", origin: nil) == .admitted(base: "http://localhost:8765"))
        #expect(check.admit(peerAddress: "192.168.1.9", host: "192.168.1.20:8765", origin: nil) == .admitted(base: "http://192.168.1.20:8765"))
        #expect(check.admit(peerAddress: "100.64.0.9", host: "100.101.102.103:8765", origin: nil) == .admitted(base: "http://100.101.102.103:8765"))
    }

    @Test func otherHostsAndAMissingHostAreRefused() {
        #expect(check.admit(peerAddress: "192.168.1.9", host: "evil.example:8765", origin: nil) == .unknownHost)
        #expect(check.admit(peerAddress: "192.168.1.9", host: "192.168.1.20:9999", origin: nil) == .unknownHost)
        #expect(check.admit(peerAddress: "192.168.1.9", host: nil, origin: nil) == .unknownHost)
    }

    @Test func aForeignOriginIsRefusedButAKnownOneIsAllowed() {
        #expect(check.admit(peerAddress: "127.0.0.1", host: "127.0.0.1:8765", origin: "https://evil.example") == .originRefused)
        #expect(check.admit(peerAddress: "127.0.0.1", host: "127.0.0.1:8765", origin: "http://192.168.1.20:8765/") == .admitted(base: "http://127.0.0.1:8765"))
    }

    @Test func withNoKnownAddressesOnlyLoopbackIsAdmitted() {
        let loopbackOnly = LocalHostCheck.build(port: 8765, addresses: [])

        #expect(loopbackOnly.admit(peerAddress: "127.0.0.1", host: "127.0.0.1:8765", origin: nil) == .admitted(base: "http://127.0.0.1:8765"))
        #expect(loopbackOnly.admit(peerAddress: "192.168.1.9", host: "192.168.1.20:8765", origin: nil) == .unknownHost)
    }

    @Test func onlyWifiAndTailnetTunnelAddressesAreUsed() {
        #expect(LocalAddresses.isUsable(interface: "en0", address: "192.168.1.20"))
        #expect(LocalAddresses.isUsable(interface: "utun4", address: "100.101.102.103"))
        #expect(!LocalAddresses.isUsable(interface: "utun2", address: "10.8.0.2"))
        #expect(!LocalAddresses.isUsable(interface: "pdp_ip0", address: "10.20.30.40"))
        #expect(!LocalAddresses.isUsable(interface: "lo0", address: "127.0.0.1"))
    }
}
