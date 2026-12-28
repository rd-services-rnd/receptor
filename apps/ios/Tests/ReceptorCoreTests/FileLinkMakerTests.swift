import Foundation
import Testing
@testable import ReceptorCore

private struct BindClient: DeviceTransferClient {
    let bound: DeviceTransfer.Link?
    let log: FileLinkTestLog
    let onBind: @Sendable () -> Void

    func bind(origin: String, url: String, device: DeviceSet.Handle, proof: DeviceTransfer.Proof) async throws -> DeviceTransfer.Link {
        log.append("bind \(origin) \(device.value) \(url)")
        onBind()
        guard let bound else { throw GatewayReplyCutOff() }
        return bound
    }

    func fetch<Saved: Sendable>(
        _ link: DeviceTransfer.Link,
        proof: DeviceTransfer.Proof,
        save: @Sendable (DeviceTransfer.FileInfo, URL) async throws -> Saved
    ) async throws -> Saved {
        throw GatewayReplyCutOff()
    }
}

@Suite("Making a file link") struct FileLinkMakerTests {
    private static let origin = "https://mcp.example"
    private static let file = ShareableFile(path: "files/a.txt", name: "a.txt", version: FileVersion(sizeBytes: 5, modifiedMs: 7))
    private static let boundUrl = "\(origin)/f/device.\(String(repeating: "t", count: 40))"

    private let fixture = FileLinkFixture()
    private let sessions = AgentSessions(instanceId: "i")

    private func buildMaker(bound: DeviceTransfer.Link? = nil, onBind: @escaping @Sendable () -> Void = {}) -> FileLinkMaker {
        FileLinkMaker(
            links: fixture.links,
            sessions: sessions,
            client: BindClient(bound: bound, log: fixture.log, onBind: onBind),
            recordInputFailure: { [log = fixture.log] in log.append($0) }
        )
    }

    private func buildAddress() throws -> FileLinkAddress {
        let route = try #require(GatewayRoute.find("0123456789ab.\(String(repeating: "0", count: 32))."))
        return FileLinkAddress(origin: Self.origin, route: route)
    }

    private static func parse(_ argv: String...) throws -> FilesShareInput {
        try FilesShareInput.parse(try IosCommandCall.parse(argv: ["files", "share", "files/a.txt"] + argv))
    }

    @Test("A phone with no address makes no link and says where to set one up")
    func noAddress() async throws {
        let input = try Self.parse()
        let expected = Reasons.fail(
            .unavailable,
            "This phone has no address a link could point to.",
            hint: "the owner can set one up in Receptor, under Settings, Receptor address."
        )
        #expect(throws: expected) {
            try buildMaker().requireReachable(input, address: nil, connectionId: "c1", ownerName: "the owner")
        }
        await #expect(throws: expected) {
            try await buildMaker().make(input, file: Self.file, address: nil, connectionId: "c1", ownerName: "the owner", clientName: "Claude")
        }
        #expect(fixture.links.listLive().isEmpty)
    }

    @Test("The link ends when the owner was told it would", arguments: [
        ([], "1 hour", 3_600_000),
        (["--ttl", "7d"], "7 days", 604_800_000),
    ] as [([String], String, Int64)])
    func shownTime(options: [String], worksFor: String, ttlMs: Int64) async throws {
        let input = try FilesShareInput.parse(try IosCommandCall.parse(argv: ["files", "share", "files/a.txt"] + options))
        let made = try await buildMaker().make(
            input, file: Self.file, address: try buildAddress(), connectionId: "c1", ownerName: "the owner", clientName: "Claude"
        )
        #expect(input.terms.worksFor == worksFor)
        #expect(made.link.expiresAtMs == fixture.clock.nowMs() + ttlMs)
    }

    @Test("A plain link points at the phone and keeps the agent's choices")
    func plainLink() async throws {
        let address = try buildAddress()
        let made = try await buildMaker().make(
            try Self.parse("--once", "--ttl", "2h"), file: Self.file, address: address, connectionId: "c1", ownerName: "the owner", clientName: "Claude"
        )
        #expect(made.url == made.link.buildUrl(origin: address.origin, route: address.route))
        #expect(made.link.isOnce)
        #expect(made.link.expiresAtMs == fixture.clock.nowMs() + 7_200_000)
        #expect(made.device == nil)
        #expect(fixture.log.list().isEmpty)
    }

    @Test("A device link needs a call through the device set, checked before the owner is asked")
    func deviceWithoutProof() throws {
        #expect(throws: Reasons.fail(.unavailable, "Use this command through the device set.")) {
            try buildMaker().requireReachable(
                try Self.parse("--device", "pad"), address: try buildAddress(), connectionId: "c1", ownerName: "the owner"
            )
        }
    }

    @Test("A device link hands out only the bound address")
    func boundLink() async throws {
        sessions.saveTransferProof(try #require(DeviceTransfer.Proof.find(String(repeating: "p", count: 40))), connectionId: "c1")
        let bound = try #require(DeviceTransfer.Link.find(origin: Self.origin, url: Self.boundUrl))
        let made = try await buildMaker(bound: bound).make(
            try Self.parse("--device", "pad"), file: Self.file, address: try buildAddress(), connectionId: "c1", ownerName: "the owner", clientName: "Claude"
        )
        #expect(made.url == Self.boundUrl)
        #expect(made.device?.value == "pad")
        #expect(fixture.log.list().count == 1)
    }

    @Test("A link that can't be bound to its device is ended")
    func failedBind() async throws {
        sessions.saveTransferProof(try #require(DeviceTransfer.Proof.find(String(repeating: "p", count: 40))), connectionId: "c1")
        await #expect(throws: Reasons.fail(.unavailable, "Couldn't share the file with that device.")) {
            try await buildMaker().make(
                try Self.parse("--device", "pad"), file: Self.file, address: try buildAddress(), connectionId: "c1", ownerName: "the owner", clientName: "Claude"
            )
        }
        #expect(fixture.links.listLive().isEmpty)
        #expect(fixture.log.list().last == FileLinkMaker.bindFailedEvent)
    }

    private static let agentPaused = Reasons.fail(
        .paused,
        "the owner paused Claude on the phone.",
        hint: "Nothing will work for this agent until they resume it in the Receptor app."
    )

    @Test("An agent paused after the owner approved its share gets no link")
    func pausedBeforeTheLink() async throws {
        fixture.owner.pauseAgent()
        await #expect(throws: Self.agentPaused) { try await makePlain() }
        fixture.owner.pauseAgent(false)
        #expect(fixture.links.listLive().isEmpty)

        fixture.owner.save(fixture.owner.find().planPauseEverything(atMs: 1).after)
        await #expect(throws: Reasons.fail(
            .paused,
            "the owner paused Receptor on the phone.",
            hint: "Nothing will work until they resume it in the Receptor app."
        )) { try await makePlain() }
        fixture.owner.save(fixture.owner.find().planResumeEverything().after)
        fixture.owner.save(fixture.owner.find().planRemoved(connectionIds: ["c1"]).after)
        await #expect(throws: Self.agentPaused) { try await makePlain() }
        #expect(fixture.store.find() == .empty)
    }

    @Test("A pause while a link is bound to its device hands out no address", arguments: [true, false])
    func pausedWhileBinding(isStillPaused: Bool) async throws {
        sessions.saveTransferProof(try #require(DeviceTransfer.Proof.find(String(repeating: "p", count: 40))), connectionId: "c1")
        let bound = try #require(DeviceTransfer.Link.find(origin: Self.origin, url: Self.boundUrl))
        let owner = fixture.owner
        let links = fixture.links
        let maker = buildMaker(bound: bound) {
            owner.pauseAgent()
            links.endAll(connectionId: "c1")
            owner.pauseAgent(isStillPaused)
        }
        let expected = isStillPaused ? Self.agentPaused : Reasons.fail(.unavailable, FileLinkMaker.bindFailedMessage)
        await #expect(throws: expected) {
            try await maker.make(
                try Self.parse("--device", "pad"), file: Self.file, address: try buildAddress(),
                connectionId: "c1", ownerName: "the owner", clientName: "Claude"
            )
        }
        #expect(fixture.links.listLive().isEmpty)
    }

    @Test("An agent signed out after the owner approved its share gets no link, and others still do")
    func signedOutBeforeTheLink() async throws {
        try signOut("c1")
        await #expect(throws: Reasons.fail(.failed, FileLinks.notSavedMessage)) { try await makePlain() }
        #expect(fixture.store.find() == .empty)
        #expect(try await makePlain(connectionId: "c2").link.connectionId == "c2")
    }

    @Test("A sign-out while a link is bound to its device hands out no address")
    func signedOutWhileBinding() async throws {
        sessions.saveTransferProof(try #require(DeviceTransfer.Proof.find(String(repeating: "p", count: 40))), connectionId: "c1")
        let bound = try #require(DeviceTransfer.Link.find(origin: Self.origin, url: Self.boundUrl))
        let oauth = fixture.oauth
        let links = fixture.links
        let maker = buildMaker(bound: bound) {
            oauth.deleteCodesAndTokens(connectionId: "c1")
            links.endAll(connectionId: "c1")
        }
        await #expect(throws: Reasons.fail(.unavailable, FileLinkMaker.bindFailedMessage)) {
            try await maker.make(
                try Self.parse("--device", "pad"), file: Self.file, address: try buildAddress(),
                connectionId: "c1", ownerName: "the owner", clientName: "Claude"
            )
        }
        #expect(fixture.links.listLive().isEmpty)
    }

    private func signOut(_ connectionId: String) throws {
        let connection = try #require(fixture.oauth.findConnection(id: connectionId))
        let ref = try #require(connection.hostedRef)
        let authority = AuthServer(
            store: fixture.oauth,
            clock: fixture.clock,
            onPending: { _ in },
            ids: SystemIds.build(),
            recordInputFailure: { _ in },
            pairing: PairingWindow(clock: fixture.clock)
        )
        #expect(authority.signOut(ref) == connection)
    }

    private func makePlain(connectionId: String = "c1") async throws -> FileLinkMade {
        try await buildMaker().make(
            try Self.parse(), file: Self.file, address: try buildAddress(),
            connectionId: connectionId, ownerName: "the owner", clientName: "Claude"
        )
    }
}
