import Foundation
@testable import Receptor
@testable import ReceptorCore
import ReceptorProtocol
import Testing

@MainActor
struct AgentCleanupTests {
    private static let healthKey = HealthOwners.buildKey(.weight, id: "w1")

    @Test func pausingAnAgentEndsItsLinksForGood() async throws {
        let fixture = try CleanupFixture()
        defer { fixture.delete() }
        let agent = fixture.saveAgent(id: "c1", clientId: "app")
        let other = fixture.saveAgent(id: "c2", clientId: "other")
        try fixture.createLink(for: agent.id)
        try fixture.createLink(for: other.id)

        let running = try #require(fixture.model.findAgent(agent.id))
        #expect(await fixture.model.pauseAgent(running) == .proven)
        #expect(fixture.links.listLive(connectionId: agent.id).isEmpty)
        #expect(fixture.model.activity.contains { $0.action == OwnerAuditAction.filesEnded.key })
        let paused = try #require(fixture.model.findAgent(agent.id))
        #expect(await fixture.model.resumeAgent(paused) == .proven)

        #expect(fixture.links.listLive().map(\.connectionId) == [other.id])
        #expect(fixture.listEndedLinks() == ["system: \(agent.name)"])
    }

    @Test func pausingAnAgentFromTheDashboardEndsItsLinks() throws {
        let fixture = try CleanupFixture()
        defer { fixture.delete() }
        let agent = fixture.saveAgent(id: "c1", clientId: "app")
        try fixture.createLink(for: agent.id)

        let ref = try #require(agent.hostedRef)
        #expect(fixture.model.applyRemote(.pauseAgent(ref)) == .applied)

        #expect(fixture.links.listLive().isEmpty)
        #expect(fixture.listEndedLinks() == ["system: \(agent.name)"])
    }

    @Test func pausingEverythingEndsEveryLinkForGood() async throws {
        for isFromDashboard in [true, false] {
            let fixture = try CleanupFixture()
            defer { fixture.delete() }
            let agents = [fixture.saveAgent(id: "c1", clientId: "app"), fixture.saveAgent(id: "c2", clientId: "other")]
            for agent in agents {
                try fixture.createLink(for: agent.id)
            }

            if isFromDashboard {
                #expect(fixture.model.applyRemote(.pause) == .applied)
            } else {
                #expect(await fixture.model.pauseEverything() == .proven)
            }
            #expect(fixture.links.listLive().isEmpty)
            #expect(await fixture.model.resumeEverything() == .proven)

            #expect(fixture.links.listLive().isEmpty)
            #expect(fixture.listEndedLinks() == agents.map { "system: \($0.name)" })
        }
    }

    @Test func aPauseOfEverythingSavedBeforeReceptorStartedEndsTheLinksAtTheStart() throws {
        let fixture = try CleanupFixture()
        defer { fixture.delete() }
        let agent = fixture.saveAgent(id: "c1", clientId: "app")
        try fixture.createLink(for: agent.id)
        let folder = fixture.files.temporary.folder
        let intentStore = FileOwnerStore(folder: folder)
        #expect(intentStore.save(intentStore.find().planPauseEverything(atMs: 1).after))

        let clock = FixedClock(nowValueMs: SharedFilesFixture.nowMs)
        let started = FileSharingAssembly(
            folder: folder,
            ownerStore: FileOwnerStore(folder: folder),
            oauthStore: fixture.model.oauthStore,
            clock: clock,
            ids: SystemIds.build()
        )
        #expect(started.links.listLive().count == 1)
        AgentFileLinks(links: started.links, audit: fixture.files.audit, findAgentName: { _ in agent.name })
            .endAndRecordForPausedAgents(in: FileOwnerStore(folder: folder).find())

        #expect(started.links.listLive().isEmpty)
        #expect(FileLinkFileStore(folder: folder).find() == .empty)
        #expect(fixture.listEndedLinks() == ["system: \(agent.name)"])
    }

    @Test func everyDisconnectFromTheDashboardRecordsTheEndedLinksOnce() throws {
        for isEveryAgent in [true, false] {
            let fixture = try CleanupFixture()
            defer { fixture.delete() }
            let agent = fixture.saveAgent(id: "c1", clientId: "app")
            try fixture.createLink(for: agent.id)

            let ref = try #require(agent.hostedRef)
            #expect(fixture.model.applyRemote(isEveryAgent ? .disconnectAll : .revokeConnection(ref)) == .applied)

            #expect(fixture.links.listLive().isEmpty)
            #expect(fixture.listEndedLinks() == ["system: \(agent.name)"])
        }
    }

    @Test func aRelaySignOutEndsTheLinksAndKeepsTheRest() throws {
        let fixture = try CleanupFixture()
        defer { fixture.delete() }
        let agent = fixture.saveAgent(id: "c1", clientId: "app")
        let other = fixture.saveAgent(id: "c2", clientId: "other")
        try fixture.giveEverything(to: [agent.id, other.id])

        let ref = try #require(agent.hostedRef)
        #expect(fixture.model.applyRemote(.signOut(ref)) == .applied)

        #expect(fixture.links.listLive(connectionId: agent.id).isEmpty)
        #expect(fixture.links.listLive(connectionId: other.id).count == 1)
        #expect(fixture.listEndedLinks() == ["system: \(agent.name)"])
        #expect(fixture.shared.store.find().listItems(connectionId: agent.id).count == 1)
        #expect(try fixture.healthOwners.find().findOwner(Self.healthKey) == agent.id)
        #expect(fixture.model.ownerStore.find().findAgent(agent.id) != nil)
    }

    @Test func anAgentSignedOutByTheRelayGetsNoNewLink() throws {
        let fixture = try CleanupFixture()
        defer { fixture.delete() }
        let agent = fixture.saveAgent(id: "c1", clientId: "app")
        let other = fixture.saveAgent(id: "c2", clientId: "other")
        let ref = try #require(agent.hostedRef)
        #expect(fixture.model.applyRemote(.signOut(ref)) == .applied)

        #expect(throws: CommandFailure.self) { try fixture.createLink(for: agent.id) }
        try fixture.createLink(for: other.id)

        #expect(fixture.links.listLive().map(\.connectionId) == [other.id])
    }

    @Test func aDisconnectRemovesTheLinksFoldersAndHealthOwnership() async throws {
        let fixture = try CleanupFixture()
        defer { fixture.delete() }
        let agent = fixture.saveAgent(id: "c1", clientId: "app")
        try fixture.giveEverything(to: [agent.id])

        await fixture.model.disconnect(try #require(fixture.model.findAgent(agent.id)))

        try fixture.expectNothingLeft(of: agent)
        #expect(fixture.listEndedLinks() == ["system: \(agent.name)"])
    }

    @Test func aConnectedAppThatSignsInAgainKeepsItsLinksUntilTheCodeExchange() async throws {
        let fixture = try CleanupFixture()
        defer { fixture.delete() }
        let client = try await fixture.registerClient()
        let agent = fixture.saveAgent(id: "c1", clientId: client)
        try fixture.giveEverything(to: [agent.id])

        let pending = try await fixture.askToSignIn(client: client)
        #expect(await fixture.model.approveSignIn(id: pending.id, mode: .careful, abilities: [.files]) == .proven)

        #expect(fixture.model.oauthStore.listConnections() == [agent])
        #expect(fixture.links.listLive(connectionId: agent.id).count == 1)
        #expect(fixture.model.ownerStore.find().findAgent(agent.id)?.abilities == [.files])

        #expect(try await fixture.redeem(pending: pending, verifier: CleanupFixture.verifier).status == 200)
        while !fixture.links.listLive(connectionId: agent.id).isEmpty {
            await Task.yield()
        }

        #expect(fixture.listEndedLinks() == ["system: \(agent.name)"])
        #expect(fixture.model.oauthStore.listConnections().map(\.id) == [agent.id])
        #expect(fixture.model.oauthStore.findConnection(id: agent.id)?.grant != agent.grant)
        #expect(fixture.shared.store.find().listItems(connectionId: agent.id).count == 1)
        #expect(try fixture.healthOwners.find().findOwner(Self.healthKey) == agent.id)
        #expect(fixture.endedRefs.isEmpty)
    }

    @Test func aReconnectShowsConnectedOnlyAfterTheCodeExchange() async throws {
        let fixture = try CleanupFixture()
        defer { fixture.delete() }
        let client = try await fixture.registerClient()
        let agent = fixture.saveAgent(id: "c1", clientId: client)
        fixture.model.oauthStore.markSignedIn(id: agent.id, atMs: 1)

        let pending = try await fixture.askToSignIn(client: client)
        #expect(await fixture.model.approveSignIn(id: pending.id, mode: .careful, abilities: [.files]) == .proven)
        #expect(fixture.model.redeemedSignIn == nil)

        #expect(try await fixture.redeem(pending: pending, verifier: CleanupFixture.verifier).status == 200)
        fixture.model.checkSignInCompletion()

        #expect(fixture.model.redeemedSignIn == pending.id)
    }

    @Test func aSignInThatArrivesWhileTheConnectPageIsOutOfSightStillEndsItsWait() async throws {
        let fixture = try CleanupFixture()
        defer { fixture.delete() }
        let client = try await fixture.registerClient()
        let wait = ConnectWait(app: .other, earlierSignInId: fixture.model.redeemedSignIn)
        fixture.model.setPairingApp(.other)
        fixture.model.setPairingApp(nil)

        let pending = try await fixture.askToSignIn(client: client)
        #expect(await fixture.model.approveSignIn(id: pending.id, mode: .careful, abilities: [.files]) == .proven)
        #expect(wait.decide(finished: fixture.model.finishedSignIn) == .waiting)
        #expect(try await fixture.redeem(pending: pending, verifier: CleanupFixture.verifier).status == 200)
        fixture.model.checkSignInCompletion()

        #expect(wait.decide(finished: fixture.model.finishedSignIn) == .leave)
    }

    @Test func anApprovedSignInTheAppNeverFinishesIsUnfinishedUntilALateCompletionWins() async throws {
        let fixture = try CleanupFixture()
        defer { fixture.delete() }
        let client = try await fixture.registerClient()
        let pending = try await fixture.askToSignIn(client: client)
        #expect(await fixture.model.approveSignIn(id: pending.id, mode: .careful, abilities: [.files]) == .proven)
        let approval = try #require(fixture.model.approvedSignIn)
        fixture.model.approvedSignIn = ApprovedSignIn(
            pendingId: approval.pendingId,
            connectionId: approval.connectionId,
            grant: approval.grant,
            app: .claude,
            approvedAtMs: approval.approvedAtMs - AuthServer.codeTtlMs - 1
        )

        #expect(fixture.model.isFinishing(for: .claude))
        #expect(!fixture.model.isFinishing(for: .chatGpt))

        await fixture.model.waitForSignInCompletion()

        #expect(fixture.model.redeemedSignIn == nil)
        #expect(fixture.model.isUnfinished(for: .claude))
        #expect(!fixture.model.isUnfinished(for: .chatGpt))
        #expect(!fixture.model.isFinishing(for: .claude))

        #expect(try await fixture.redeem(pending: pending, verifier: CleanupFixture.verifier).status == 200)
        fixture.model.checkSignInCompletion()

        #expect(fixture.model.redeemedSignIn == pending.id)
        #expect(!fixture.model.isUnfinished(for: .claude))
    }

    @Test func aSignInCodeWithTheWrongVerifierCleansUpItsConnection() async throws {
        let fixture = try CleanupFixture()
        defer { fixture.delete() }
        let client = try await fixture.registerClient()
        let pending = try await fixture.askToSignIn(client: client)
        #expect(await fixture.model.approveSignIn(id: pending.id, mode: .careful, abilities: [.files]) == .proven)
        let id = try #require(fixture.model.agents.first?.id)
        let agent = try #require(fixture.model.oauthStore.findConnection(id: id))
        try fixture.giveEverything(to: [agent.id])

        #expect(try await fixture.redeem(pending: pending, verifier: String(repeating: "b", count: 50)).status == 400)
        while !fixture.model.agents.isEmpty {
            await Task.yield()
        }

        try fixture.expectNothingLeft(of: agent)
    }

    @Test func aReconnectThatKeepsTheConnectionKeepsItsFoldersLinksAndHealthOwnership() async throws {
        let fixture = try CleanupFixture()
        defer { fixture.delete() }
        let client = try await fixture.registerClient()
        let agent = fixture.saveAgent(id: "c1", clientId: client)
        try fixture.giveEverything(to: [agent.id])

        let pending = try await fixture.askToSignIn(client: client)
        fixture.model.pendingTarget = .forApproval(reconnecting: agent, clientName: agent.clientName)
        #expect(await fixture.model.approveSignIn(id: pending.id, mode: .careful, abilities: [.files]) == .proven)

        #expect(fixture.model.agents.map(\.id) == [agent.id])
        #expect(fixture.links.listLive(connectionId: agent.id).count == 1)
        #expect(fixture.shared.store.find().listItems(connectionId: agent.id).count == 1)
        #expect(try fixture.healthOwners.find().findOwner(Self.healthKey) == agent.id)
    }

    @MainActor
    private final class CleanupFixture {
        static let verifier = String(repeating: "a", count: 50)

        let files: SharedFilesFixture
        let links: FileLinks
        let references = ActivityReferences.buildInMemory()
        let healthOwners: FileHealthOwnerStore
        let model: OwnerModel
        let authority: AuthServer
        private let pairing: PairingWindow
        private let pendings: AsyncStream<PendingAuthorization>
        private(set) var endedRefs: [ConnectionRef] = []

        var shared: SharedFiles { files.shared }

        init() throws {
            files = try SharedFilesFixture()
            let folder = files.temporary.folder
            let clock = FixedClock(nowValueMs: SharedFilesFixture.nowMs)
            let ownerStore = FileOwnerStore(folder: folder)
            let oauth = InMemoryOAuthStore()
            links = FileLinks(
                store: FileLinkFileStore(folder: folder),
                clock: clock,
                ids: SystemIds.build(),
                findRefusal: { ownerStore.find().findLinkRefusal(connectionId: $0) },
                isSignedIn: { oauth.hasCodeOrUnusedRefreshToken(connectionId: $0, nowMs: clock.nowMs()) },
                onEnd: { [references] in references.endLinks($0) },
                recordFailure: { _ in }
            )
            healthOwners = FileHealthOwnerStore(folder: folder)
            model = OwnerModel(
                ownerStore: ownerStore,
                oauthStore: oauth,
                audit: files.audit,
                biometric: CountingBiometric(),
                clock: clock,
                status: FileStatusPublisher(folder: folder)
            )
            pairing = PairingWindow(clock: clock)
            pairing.hold()
            let (pendings, sink) = AsyncStream.makeStream(of: PendingAuthorization.self)
            self.pendings = pendings
            authority = AuthServer(
                store: oauth,
                clock: clock,
                onPending: { sink.yield($0) },
                onRemoved: { [model] in model.handleRemoval($0) },
                onReplaced: { [model] in model.handleReplacement($0) },
                ids: SystemIds.build(),
                recordInputFailure: { _ in },
                pairing: pairing
            )
            model.authority = authority
            #expect(model.ownerStore.save(OwnerState(
                hasFinishedWelcome: true,
                pause: .on,
                deviceAbilities: Set(IosAbility.allCases),
                agents: [:]
            )))
            model.refresh()
            let cleanup = AgentCleanup(
                sessions: AgentSessions(instanceId: "test"),
                healthOwners: healthOwners,
                agentLinks: AgentFileLinks(
                    links: links,
                    audit: files.audit,
                    findAgentName: { oauth.findConnection(id: $0)?.name }
                ),
                references: references,
                downloads: RunningDownloads(),
                sharedFiles: SharedFilesModel(shared: files.shared, owner: model, ids: SystemIds.build(), removeNotice: { _ in })
            )
            cleanup.watchConnections(of: model)
            model.onStateChange = { cleanup.handleStateChange($0) }
            model.onConnectionEnded = { [weak self] in self?.endedRefs.append($0) }
        }

        func saveAgent(id: String, clientId: String) -> Connection {
            let connection = Connection(
                id: id,
                clientId: clientId,
                clientName: "Claude",
                redirectUri: "http://localhost:5555/callback",
                grant: "rg_\(id)",
                createdAt: 0,
                lastUsedAt: 0,
                path: .receptorAddress
            )
            model.oauthStore.saveConnection(connection)
            model.oauthStore.saveToken(OAuthStoreScenario.buildToken(id, kind: .refresh, connection: id, expiresAt: .max))
            let access = AgentAccess(record: .build(.careful), abilities: Set(IosAbility.allCases), pause: .on)
            let state = model.ownerStore.find()
            #expect(model.ownerStore.save(state.with(agents: state.agents.merging([id: access]) { $1 })))
            model.refresh()
            return connection
        }

        func createLink(for connectionId: String) throws {
            _ = try links.create(NewFileLink(
                connectionId: connectionId,
                path: "files/a.txt",
                name: "a.txt",
                version: FileVersion(sizeBytes: 5, modifiedMs: 7),
                ttlMs: 60_000,
                isOnce: false
            ))
        }

        func giveEverything(to connectionIds: [String]) throws {
            for id in connectionIds {
                try createLink(for: id)
            }
            try files.write("hello", at: "invoices/a.txt")
            try files.share("invoices", with: connectionIds)
            let owner = try #require(connectionIds.first)
            try healthOwners.update { try $0.claiming([healthKey], for: owner) }
        }

        func registerClient() async throws -> String {
            let reply = await authority.register(metadata: [
                "client_name": .string("Claude"),
                "redirect_uris": .array([.string("http://localhost:5555/callback")]),
            ])
            return try #require(reply.body["client_id"]?.stringValue)
        }

        func askToSignIn(client: String) async throws -> PendingAuthorization {
            _ = await authority.authorize(params: [
                "client_id": client,
                "redirect_uri": "http://localhost:5555/callback",
                "response_type": "code",
                "code_challenge": OAuthCrypto.sha256Base64Url(Self.verifier),
                "code_challenge_method": "S256",
            ], clientMetadata: nil, issuer: "https://phone.example", resource: "https://phone.example/mcp", source: .gateway)
            let pending = try #require(await pendings.first { @Sendable _ in true })
            model.showSignIn(pending)
            return pending
        }

        func redeem(pending: PendingAuthorization, verifier: String) async throws -> AuthReply {
            let redirect = try #require(await authority.poll(pendingId: pending.id).redirect)
            let code = try #require(URLComponents(string: redirect)?.queryItems?.first { $0.name == "code" }?.value)
            return await authority.token(
                form: [
                    "grant_type": "authorization_code",
                    "code": code,
                    "client_id": pending.clientId,
                    "code_verifier": verifier,
                ],
                basic: nil,
                resource: "https://phone.example/mcp"
            )
        }

        func listEndedLinks() -> [String] {
            model.audit.recent(limit: 50)
                .filter { $0.action == OwnerAuditAction.filesEnded.key }
                .map { "\($0.actor): \($0.detail)" }
        }

        func expectNothingLeft(of connection: Connection) throws {
            #expect(links.listLive(connectionId: connection.id).isEmpty)
            #expect(shared.store.find().listItems(connectionId: connection.id).isEmpty)
            #expect(try healthOwners.find() == .none)
            #expect(model.ownerStore.find().findAgent(connection.id) == nil)
            let ref = try #require(connection.hostedRef)
            #expect(endedRefs == [ref])
        }

        func delete() {
            files.delete()
        }
    }
}
