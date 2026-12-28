import Foundation
import ReceptorCore
import Testing
@testable import Receptor

@MainActor
struct SharedFilesModelTests {
    private struct Sharing {
        let fixture: SharedFilesFixture
        let owner: OwnerModel
        let model: SharedFilesModel
        let biometric: CountingBiometric
    }

    private func build() throws -> Sharing {
        let fixture = try SharedFilesFixture()
        let folder = fixture.temporary.folder
        let store = FileOwnerStore(folder: folder)
        let access = AgentAccess(record: .build(.careful), abilities: Set(IosAbility.allCases), pause: .on)
        #expect(store.save(OwnerState(
            hasFinishedWelcome: true,
            pause: .on,
            deviceAbilities: Set(IosAbility.allCases),
            agents: ["c1": access, "c2": access]
        )))
        let oauth = InMemoryOAuthStore()
        oauth.saveConnection(OwnerFixture.buildConnection(id: "c1", name: "Claude"))
        oauth.saveConnection(OwnerFixture.buildConnection(id: "c2", name: "ChatGPT"))
        let biometric = CountingBiometric()
        let owner = OwnerModel(
            ownerStore: store,
            oauthStore: oauth,
            audit: fixture.audit,
            biometric: biometric,
            clock: FixedClock(nowValueMs: SharedFilesFixture.nowMs),
            status: FileStatusPublisher(folder: folder)
        )
        owner.authority = AuthServer(
            store: oauth,
            clock: owner.clock,
            onPending: { _ in },
            ids: SystemIds.build(),
            recordInputFailure: { _ in },
            pairing: PairingWindow(clock: owner.clock)
        )
        owner.refresh()
        let model = SharedFilesModel(shared: fixture.shared, owner: owner, ids: SystemIds.build(), removeNotice: { _ in })
        return Sharing(fixture: fixture, owner: owner, model: model, biometric: biometric)
    }

    private func ask(_ sharing: Sharing, connectionId: String = "c1") throws -> FileRequest {
        let request = FileRequest(
            id: "r1",
            connectionId: connectionId,
            words: try RequestWords.parse("invoices"),
            askedAtMs: SharedFilesFixture.nowMs
        )
        let saved: Void? = sharing.fixture.shared.store.change { state in
            (state.adding(request, nowMs: SharedFilesFixture.nowMs), ())
        }
        #expect(saved != nil)
        sharing.model.refresh()
        return request
    }

    private func pick(_ sharing: Sharing) throws -> PickedItem {
        try sharing.fixture.write("one", at: "picked/Invoices/a.txt")
        return try #require(sharing.model.pick(sharing.fixture.getUrl("picked/Invoices")))
    }

    private func listAudit(_ sharing: Sharing) -> [String] {
        sharing.fixture.audit.recent(limit: 20).map { "\($0.action) \($0.detail) \($0.outcome)" }
    }

    @Test func aFolderPickedForARequestGoesOnlyToTheAgentThatAsked() async throws {
        let sharing = try build()
        defer { sharing.fixture.delete() }
        let request = try ask(sharing)

        let proof = await sharing.model.share(try pick(sharing), for: request)

        #expect(proof == .proven)
        #expect(sharing.biometric.askCount == 1)
        #expect(sharing.model.listItems(connectionId: "c1").map(\.name) == ["Invoices"])
        #expect(sharing.model.listItems(connectionId: "c2").isEmpty)
        #expect(sharing.model.openRequests.isEmpty)
        #expect(listAudit(sharing) == ["files.share_on Claude: Invoices ok"])
    }

    @Test func aRequestAnsweredElsewhereSharesNothing() async throws {
        let sharing = try build()
        defer { sharing.fixture.delete() }
        let request = try ask(sharing)
        sharing.model.decline(request)

        let proof = await sharing.model.share(try pick(sharing), for: request)

        #expect(proof == .notProven(.failed))
        #expect(sharing.model.items.isEmpty)
        #expect(listAudit(sharing) == ["files.request Claude declined"])
    }

    @Test func anAddedFolderReachesNoAgentUntilOneIsChosen() async throws {
        let sharing = try build()
        defer { sharing.fixture.delete() }

        let item = try #require(sharing.model.add(try pick(sharing)))
        #expect(item.connectionIds.isEmpty)
        #expect(sharing.biometric.askCount == 0)

        let agent = try #require(sharing.owner.findAgent("c2"))
        #expect(await sharing.model.setShared(item, with: agent, isShared: true) == .proven)
        #expect(sharing.biometric.askCount == 1)
        #expect(sharing.model.listItems(connectionId: "c1").isEmpty)
        #expect(sharing.model.listItems(connectionId: "c2").map(\.id) == [item.id])

        #expect(await sharing.model.setShared(item, with: agent, isShared: false) == .proven)
        #expect(sharing.biometric.askCount == 1)
        #expect(sharing.model.listItems(connectionId: "c2").isEmpty)
    }

    @Test func addingTheSameFolderAgainKeepsOneItemAndItsAgents() async throws {
        let sharing = try build()
        defer { sharing.fixture.delete() }
        _ = await sharing.model.share(try pick(sharing), for: try ask(sharing))

        let again = try #require(sharing.model.add(try pick(sharing)))

        #expect(sharing.model.items.count == 1)
        #expect(again.connectionIds == ["c1"])
    }

    @Test func aDisconnectedAgentLosesItsFoldersAndRequests() async throws {
        let sharing = try build()
        defer { sharing.fixture.delete() }
        _ = await sharing.model.share(try pick(sharing), for: try ask(sharing))

        sharing.model.forget(connectionId: "c1")

        #expect(sharing.model.items.map(\.connectionIds) == [[]])
        #expect(sharing.fixture.shared.store.find().requests.isEmpty)
    }

    @Test func signingInAgainKeepsOnlyTheFoldersChosenThisTime() async throws {
        let sharing = try build()
        defer { sharing.fixture.delete() }
        _ = await sharing.model.share(try pick(sharing), for: try ask(sharing))
        let itemId = try #require(sharing.model.items.first?.id)

        #expect(sharing.model.chooseAtSignIn(itemIds: [itemId], connectionId: "c1", agentName: "Claude") == .proven)
        #expect(sharing.model.listItems(connectionId: "c1").map(\.id) == [itemId])
        #expect(listAudit(sharing) == ["files.share_on Claude: Invoices ok"])

        #expect(sharing.model.chooseAtSignIn(itemIds: [], connectionId: "c1", agentName: "Claude") == .proven)
        #expect(sharing.model.listItems(connectionId: "c1").isEmpty)
        #expect(sharing.model.items.map(\.id) == [itemId])
        #expect(listAudit(sharing).first == "files.share_off Claude: Invoices ok")
    }

    @Test func aRemovedFolderIsGoneForEveryAgent() async throws {
        let sharing = try build()
        defer { sharing.fixture.delete() }
        let item = try #require(sharing.model.add(try pick(sharing)))

        #expect(sharing.model.remove(item) == .proven)

        #expect(sharing.model.items.isEmpty)
        #expect(FileManager.default.fileExists(atPath: sharing.fixture.getUrl("picked/Invoices/a.txt").path(percentEncoded: false)))
    }
}
