import Foundation
import Testing
@testable import ReceptorCore

final class MetadataFetchLog: @unchecked Sendable {
    private let lock = NSLock()
    private var downloads: [String] = []
    private var failures: [String] = []

    func addDownload(_ url: String) { lock.withLock { downloads.append(url) } }
    func addFailure(_ failure: String) { lock.withLock { failures.append(failure) } }
    func listDownloads() -> [String] { lock.withLock { downloads } }
    func listFailures() -> [String] { lock.withLock { failures } }
}

@Suite("Client metadata fetch") struct ClientMetadataFetchTests {
    static let clientId = "https://claude.ai/oauth/mcp-oauth-client-metadata"
    static let publicAddress: [UInt8] = [160, 79, 104, 10]

    static func buildDocument(clientId: String = clientId) -> String {
        "{\"client_id\":\"\(clientId)\",\"client_name\":\"Claude\",\"redirect_uris\":[\"\(PhoneHttpHarness.redirect)\"]}"
    }

    static func build(
        log: MetadataFetchLog = MetadataFetchLog(),
        addresses: [[UInt8]]? = [publicAddress],
        status: Int = 200,
        body: String = buildDocument()
    ) -> ClientMetadataFetch {
        ClientMetadataFetch(
            resolve: { _ in addresses },
            download: { url, _ in
                log.addDownload(url.absoluteString)
                return ClientMetadataDownload(status: status, body: Data(body.utf8))
            },
            recordFailure: { log.addFailure($0) }
        )
    }

    @Test func aPublicHttpsDocumentIsRead() async {
        let metadata = await Self.build().fetch(Self.clientId)
        #expect(metadata?["client_name"] == .string("Claude"))
    }

    @Test func aHostWithAnyPrivateAddressIsNeverFetched() async {
        let log = MetadataFetchLog()
        let fetch = Self.build(log: log, addresses: [Self.publicAddress, [10, 0, 0, 1]])
        #expect(await fetch.fetch(Self.clientId) == nil)
        #expect(log.listDownloads().isEmpty)
        #expect(log.listFailures() == ["OAuth client metadata host not public"])
    }

    @Test func aHostThatResolvesToNothingIsNeverFetched() async {
        let log = MetadataFetchLog()
        #expect(await Self.build(log: log, addresses: []).fetch(Self.clientId) == nil)
        #expect(await Self.build(log: log, addresses: nil).fetch(Self.clientId) == nil)
        #expect(log.listDownloads().isEmpty)
    }

    @Test func onlyHttpsAddressesAreFetched() async {
        let log = MetadataFetchLog()
        #expect(await Self.build(log: log).fetch("http://claude.ai/oauth/mcp-oauth-client-metadata") == nil)
        #expect(log.listDownloads().isEmpty)
    }

    @Test func aReplyThatIsNotOkOrTooLargeIsRefused() async {
        #expect(await Self.build(status: 302).fetch(Self.clientId) == nil)
        let padded = Self.buildDocument() + String(repeating: " ", count: Int(ClientMetadataFetch.maxBytes))
        #expect(await Self.build(body: padded).fetch(Self.clientId) == nil)
        #expect(await Self.build(body: "[]").fetch(Self.clientId) == nil)
    }

    @Test func theDownloadIsAskedToStopAtTheLimit() async {
        let limits = MetadataFetchLog()
        let fetch = ClientMetadataFetch(
            resolve: { _ in [Self.publicAddress] },
            download: { _, maxBytes in
                limits.addDownload(String(maxBytes))
                return nil
            },
            recordFailure: { _ in }
        )
        #expect(await fetch.fetch(Self.clientId) == nil)
        #expect(limits.listDownloads() == [String(GatewayBodyLimit.clientMetadata.maxBytes)])
    }
}
