import Foundation
import Testing
@testable import ReceptorCore

private struct OAuthVectorFixture: Decodable {
    let uriCases: [String]
    let uriMatrixSha256: String
}

@Suite struct OAuthUriAndHostTests {
    @Test func idsGenerateExpectedTokensAndShortIds() {
        let ids = Ids(
            fillBytes: { count in
                Data((0..<count).map { UInt8(($0 * 13 + 7) & 0xff) })
            },
            nextInt: { bound in
                precondition(bound == 32)
                return 5
            }
        )
        #expect(ids.token(bytes: 0) == "")
        #expect(ids.token(bytes: 3) == "BxQh")
        #expect(ids.short(length: 0) == "")
        #expect(ids.short(length: -1) == "")
        let shortId = ids.short()
        #expect(Ids.isShort(shortId))
        #expect(shortId == "ffffff")
        #expect(!Ids.isShort("123456"))
        #expect(!Ids.isShort("abc"))

        let systemToken = SystemIds.shared.token()
        #expect(systemToken.count == 43)
        #expect(Ids.isShort(SystemIds.shared.short()))
    }

    @Test func redirectAcceptanceAndMatchingMatchJvmDigest() throws {
        let fixture = try VectorFiles.decode(OAuthVectorFixture.self, from: "oauth-pkce-and-replay.json")
        var output = ""
        for uri in fixture.uriCases {
            let parsed = OAuthUriInput.parse(uri, recordInputFailure: { _ in })
            output.append(parsed.isRedirectAllowed ? "true\n" : "false\n")
            for requested in fixture.uriCases {
                let reqParsed = OAuthUriInput.parse(requested, recordInputFailure: { _ in })
                let matched = AuthServer.redirectMatches(uri, requested: reqParsed, recordInputFailure: { _ in })
                output.append(matched ? "true\n" : "false\n")
            }
        }
        #expect(fixture.uriCases.count * (fixture.uriCases.count + 1) == 1122)
        #expect(OAuthCrypto.sha256Hex(output) == fixture.uriMatrixSha256)
    }

    @Test func anAppsReturnAddressIsNamedByItsSchemeNotByTheHostItClaims() {
        let cases: [(String, String?)] = [
            ("claude.ai:/callback", "claude.ai://"),
            ("com.evil.app://claude.ai/callback", "com.evil.app://"),
            ("com.example.app:/callback", "com.example.app://"),
            ("https://claude.ai/callback", "claude.ai"),
            ("HTTP://localhost:3000/callback", "localhost"),
            ("", nil),
        ]
        for (address, expected) in cases {
            #expect(OAuthUriInput.parse(address, recordInputFailure: { _ in }).receiver == expected, "\(address)")
        }
    }

    @Test func aReturnAddressWithNoReadableHostOrSchemeNamesNoReceiver() {
        let addresses = [
            "claude.ai",
            "//claude.ai/callback",
            "https://claude.ai\\@evil.example/callback",
            "https://claude.ai@evil.example/callback",
            "https://claude.ai /callback",
            "https:/claude.ai/callback",
            "http:claude.ai",
            "HTTPS://claude.ai:port/callback",
        ]
        for address in addresses {
            #expect(OAuthUriInput.parse(address, recordInputFailure: { _ in }).receiver == nil, "\(address)")
        }
    }

    @Test func anAppThatGivesNoNameIsNamedByWhereItsSignInReturns() {
        let cases = [
            ("claude.ai:/callback", "claude.ai://"),
            ("com.evil.app://claude.ai/callback", "com.evil.app://"),
            ("https://claude.ai/callback", "claude.ai"),
        ]
        for (address, expected) in cases {
            let input = RegistrationInput.parse(["redirect_uris": .array([.string(address)])], recordInputFailure: { _ in })
            #expect(input == .client(redirectUris: [address], authMethod: "none", name: expected))
        }
    }

    @Test func tailnetAddressesMatchSlash10RangeOnly() {
        let cases: [(String, Bool)] = [
            ("100.63.255.255", false),
            ("100.64.0.0", true),
            ("100.100.1.2", true),
            ("100.127.255.255", true),
            ("100.128.0.0", false),
            ("101.64.0.1", false),
            ("127.0.0.1", false),
            ("100.64.1", false),
            ("100.64.x.1", false),
            ("fd7a:115c:a1e0::1", false),
            ("", false),
        ]
        for (ip, expected) in cases {
            #expect(isTailnetAddress(ip) == expected)
        }
    }

    @Test func loopbackHostsAreCaseSensitiveAndIncludeIpv6() {
        for host in ["localhost", "127.0.0.1", "[::1]", "::1", "0:0:0:0:0:0:0:1"] {
            #expect(isLoopbackHost(host))
        }
        for host in ["LOCALHOST", "127.0.0.2", "remote.example", nil] {
            #expect(!isLoopbackHost(host))
        }
    }

    @Test func hostAllowListAdmitsThePhonesLocalAddressesAndTheirOrigins() {
        let hosts = HostAllowList.build(
            port: 8765,
            tailnetAddress: nil,
            tailnetName: nil,
            localAddresses: ["192.168.1.20"]
        )
        #expect(
            hosts.admit(HttpOriginInput.parse(peerAddress: "192.168.1.9", requestHost: "192.168.1.20:8765"))
                == .admitted(base: "http://192.168.1.20:8765", path: .local)
        )
        #expect(hosts.admit(HttpOriginInput.parse(peerAddress: "192.168.1.9", requestHost: "192.168.1.21:8765")) == .refused)
        #expect(hosts.isOriginAllowed("http://192.168.1.20:8765"))
        #expect(!hosts.isOriginAllowed("http://192.168.1.21:8765"))
    }

    @Test func hostAllowListAdmitsLoopbackAndTailnetHostsAndChecksOrigins() {
        let hosts = HostAllowList.build(
            port: 8977,
            tailnetAddress: "100.101.102.103",
            tailnetName: "phone.tailnet-name.ts.net."
        )
        #expect(
            hosts.admit(HttpOriginInput.parse(peerAddress: "127.0.0.1", requestHost: "127.0.0.1:8977"))
                == .admitted(base: "http://127.0.0.1:8977", path: .local)
        )
        #expect(
            hosts.admit(HttpOriginInput.parse(peerAddress: "127.0.0.1", requestHost: "LocalHost:8977"))
                == .admitted(base: "http://localhost:8977", path: .local)
        )
        #expect(
            hosts.admit(HttpOriginInput.parse(peerAddress: "100.64.0.9", requestHost: "100.101.102.103:8977"))
                == .admitted(base: "http://100.101.102.103:8977", path: .tailnet)
        )
        #expect(
            hosts.admit(HttpOriginInput.parse(peerAddress: "100.64.0.9", requestHost: "phone.tailnet-name.ts.net:8977"))
                == .admitted(base: "http://phone.tailnet-name.ts.net:8977", path: .tailnet)
        )
        #expect(
            hosts.admit(HttpOriginInput.parse(peerAddress: "100.64.0.9", requestHost: "PHONE:8977"))
                == .admitted(base: "http://phone:8977", path: .tailnet)
        )

        let refused: [(String, String)] = [
            ("127.0.0.1", "evil.example:8977"),
            ("127.0.0.1", "127.0.0.1:8978"),
            ("127.0.0.1", "localhost"),
            ("100.64.0.9", "rebind.attacker.example:8977"),
            ("192.168.1.5", "100.101.102.103:8977.evil.example"),
            ("127.0.0.1", "localhost:x"),
            ("127.0.0.1", ""),
            ("127.0.0.1", "phone:8977"),
            ("192.168.1.5", "phone:8977"),
            ("100.64.0.9", "phone:8978"),
            ("100.64.0.9", "tailnet-name:8977"),
            ("100.64.0.9", "other:8977"),
            ("100.64.0.9", "100:8977"),
            ("127.0.0.1", "mcp.example.test"),
            ("100.64.0.9", "https://mcp.example.test"),
        ]
        for (peer, host) in refused {
            #expect(hosts.admit(HttpOriginInput.parse(peerAddress: peer, requestHost: host)) == .refused)
        }

        for origin in ["http://127.0.0.1:8977", "http://localhost:8977/", "http://phone.tailnet-name.ts.net:8977"] {
            #expect(hosts.isOriginAllowed(origin))
        }
        for origin in ["null", "http://evil.example", "https://mcp.example.test", "http://127.0.0.1:8978", "https://localhost:8977"] {
            #expect(!hosts.isOriginAllowed(origin))
        }
    }
}
