import Foundation
import ReceptorCore
import Testing
#if canImport(Glibc)
import Glibc
#else
import Darwin
#endif

@Suite("Public IP address") struct PublicIpAddressTests {
    private static func toBytes(_ text: String) -> [UInt8] {
        if text.contains(":") {
            var address = in6_addr()
            #expect(inet_pton(AF_INET6, text, &address) == 1, "\(text)")
            return withUnsafeBytes(of: &address) { Array($0) }
        }
        var address = in_addr()
        #expect(inet_pton(AF_INET, text, &address) == 1, "\(text)")
        return withUnsafeBytes(of: &address) { Array($0) }
    }

    @Test func onlyAddressesThatRouteOnTheInternetCountAsPublic() {
        let cases: [(String, Bool)] = [
            ("1.1.1.1", true),
            ("8.8.8.8", true),
            ("100.63.255.255", true),
            ("100.128.0.0", true),
            ("172.32.0.1", true),
            ("2606:4700:4700::1111", true),
            ("::ffff:1.1.1.1", true),
            ("64:ff9b::808:808", true),
            ("0.0.0.0", false),
            ("10.1.2.3", false),
            ("100.64.0.1", false),
            ("100.101.102.103", false),
            ("100.127.255.255", false),
            ("127.0.0.1", false),
            ("169.254.169.254", false),
            ("172.16.0.1", false),
            ("172.31.255.255", false),
            ("192.168.1.1", false),
            ("198.18.0.1", false),
            ("224.0.0.1", false),
            ("255.255.255.255", false),
            ("::", false),
            ("::1", false),
            ("::ffff:127.0.0.1", false),
            ("::ffff:100.100.100.100", false),
            ("::10.0.0.1", false),
            ("64:ff9b::a00:1", false),
            ("fc00::1", false),
            ("fd7a:115c:a1e0::1", false),
            ("fe80::1", false),
            ("ff02::1", false),
            ("2001:db8::1", false),
            ("2001::1", false),
            ("64:ff9b:1::a00:1", false),
            ("100::1", false),
            ("3fff::1", false),
            ("2002:a00:1::", false),
            ("2002:7f00:1::", false),
            ("2002:808:808::", true),
        ]
        for (address, expected) in cases {
            #expect(PublicIpAddress.isPublic(Self.toBytes(address)) == expected, "\(address)")
        }
        #expect(!PublicIpAddress.isPublic([0, 0, 0, 0, 0]))
    }
}
