import Foundation
import Testing
@testable import ReceptorCore

@Suite("An agent's file links end with its access") struct AgentFileLinksTests {
    private let fixture = FileLinkFixture()
    private let audit = AuditLog(store: InMemoryAuditStore(), clock: FileLinkTestClock())

    private func build(_ links: FileLinks) -> AgentFileLinks {
        AgentFileLinks(links: links, audit: audit, findAgentName: { ["c1": "Claude", "c2": "ChatGPT"][$0] })
    }

    private func change(_ next: OwnerState) {
        fixture.owner.save(next)
        build(fixture.links).endAndRecordForPausedAgents(in: next)
    }

    private func findStatus(_ link: FileLink, links: FileLinks? = nil) async throws -> Int? {
        let owner = fixture.owner
        let answers = FileLinkAnswers(links: links ?? fixture.links, downloads: RunningDownloads(), ports: FileLinkPorts(
            isHeld: { owner.find().isDownloadHeld($0) },
            canServe: { owner.find().canServeDownload($0) },
            open: { link in
                OpenedFile(contentType: "text/plain", version: link.version, chunks: AsyncThrowingStream { continuation in
                    continuation.yield(Data("hello".utf8))
                    continuation.finish()
                })
            },
            recordDownload: { _, _ in },
            recordHeldDownload: { _ in },
            askToKeepOpen: { _ in }
        ))
        return try await ServedDownload.serve(answers, token: link.token).head["status"]?.intValue
    }

    private func listRecorded() -> [String] {
        audit.recent(limit: 50).reversed().map { "\($0.actor) \($0.action) \($0.detail) \($0.outcome)" }
    }

    @Test("Pausing one agent, on the phone or from the dashboard, ends its links for good and no one else's", arguments: [true, false])
    func pauseOneAgent(isFromDashboard: Bool) async throws {
        let links = [try fixture.create(), try fixture.create(name: "b.txt")]
        let other = try fixture.create(connectionId: "c2")
        #expect(try await findStatus(links[0]) == 200)

        let state = fixture.owner.find()
        change(isFromDashboard
            ? state.planRemoteNarrowing(.pauseAgent(try ConnectionRef.parse("c1")), agentNames: ["c1": "Claude"], atMs: 1).after
            : state.planAgentPause(true, connectionId: "c1", name: "Claude", atMs: 1).after)
        #expect(fixture.store.find().links == [other])
        change(fixture.owner.find().planAgentPause(false, connectionId: "c1", name: "Claude", atMs: 2).after)

        for link in links {
            #expect(try await findStatus(link) == 404)
        }
        #expect(try await findStatus(other) == 200)
        #expect(listRecorded() == ["system files.ended Claude ok"])
    }

    @Test("Pausing everything, on the phone or from the dashboard, ends every link for good", arguments: [true, false])
    func pauseEverything(isFromDashboard: Bool) async throws {
        let links = [try fixture.create(), try fixture.create(name: "b.txt"), try fixture.create(connectionId: "c2")]
        #expect(try await findStatus(links[0]) == 200)

        let state = fixture.owner.find()
        change(isFromDashboard
            ? state.planRemoteNarrowing(.pause, agentNames: [:], atMs: 1).after
            : state.planPauseEverything(atMs: 1).after)
        #expect(fixture.store.find() == .empty)
        change(fixture.owner.find().planResumeEverything().after)

        for link in links {
            #expect(try await findStatus(link) == 404)
        }
        #expect(listRecorded() == ["system files.ended Claude ok", "system files.ended ChatGPT ok"])
        #expect(try await findStatus(try fixture.create()) == 200)
    }

    @Test("Pausing everything records only the agents that had live links")
    func pauseEverythingWithOneLiveAgent() throws {
        _ = try fixture.create()
        fixture.clock.advance(ms: 1000)
        _ = try fixture.create(connectionId: "c2")
        change(fixture.owner.find().planPauseEverything(atMs: 1).after)
        #expect(listRecorded() == ["system files.ended ChatGPT ok"])
    }

    @Test("Links left by a pause of everything that Receptor closed on are never served, and end at the next start")
    func closedAfterPausingEverything() async throws {
        let link = try fixture.create()
        fixture.owner.save(fixture.owner.find().planPauseEverything(atMs: 1).after)

        let restarted = fixture.restart()
        #expect(try await findStatus(link, links: restarted) == 404)
        build(restarted).endAndRecordForPausedAgents(in: fixture.owner.find())
        fixture.owner.save(fixture.owner.find().planResumeEverything().after)

        #expect(try await findStatus(link, links: restarted) == 404)
        #expect(try await findStatus(link, links: fixture.restart()) == 404)
        #expect(listRecorded() == ["system files.ended Claude ok"])
    }

    @Test("Links left by a pause that Receptor closed on are never served, and end at the next start")
    func closedAfterThePause() async throws {
        let link = try fixture.create()
        let other = try fixture.create(connectionId: "c2")
        fixture.owner.pauseAgent()

        let restarted = fixture.restart()
        #expect(try await findStatus(link, links: restarted) == 404)
        build(restarted).endAndRecordForPausedAgents(in: fixture.owner.find())
        fixture.owner.pauseAgent(false)

        #expect(try await findStatus(link, links: restarted) == 404)
        #expect(try await findStatus(link, links: fixture.restart()) == 404)
        #expect(try await findStatus(other, links: restarted) == 200)
        build(restarted).endAndRecordForPausedAgents(in: fixture.owner.find())
        #expect(listRecorded() == ["system files.ended Claude ok"])
    }

    @Test("Ended links are recorded once, with the name the agent had")
    func recordedOnce() throws {
        _ = try fixture.create()
        _ = try fixture.create(connectionId: "c2")
        let agentLinks = build(fixture.links)
        agentLinks.endAndRecord(connectionId: "c1", agentName: "Work laptop")
        agentLinks.endAndRecord(connectionId: "c1", agentName: "Work laptop")
        agentLinks.endAndRecord(connectionId: "c2")
        #expect(listRecorded() == ["system files.ended Work laptop ok", "system files.ended ChatGPT ok"])
        #expect(fixture.store.find() == .empty)
    }

    @Test("Nothing is recorded when no link was live, or when the agent ended its own")
    func nothingToRecord() throws {
        let agentLinks = build(fixture.links)
        agentLinks.endAndRecord(connectionId: "c1")
        _ = try fixture.create()
        fixture.clock.advance(ms: 1000)
        agentLinks.endAndRecord(connectionId: "c1")
        _ = try fixture.create()
        #expect(try fixture.links.revoke(.all, connectionId: "c1", by: .agent) == 1)
        change(fixture.owner.find().planAgentPause(true, connectionId: "c1", name: "Claude", atMs: 1).after)
        #expect(listRecorded().isEmpty)
    }

    @Test("Links whose end couldn't be saved are saved as ended at the next change")
    func endSavedLater() throws {
        _ = try fixture.create()
        fixture.store.failSaves()
        change(fixture.owner.find().planAgentPause(true, connectionId: "c1", name: "Claude", atMs: 1).after)
        #expect(fixture.log.list() == [FileLinks.endNotSavedEvent])
        fixture.store.allowSaves()
        change(fixture.owner.find().planAgentPause(false, connectionId: "c1", name: "Claude", atMs: 2).after)
        #expect(fixture.restart().listLive().isEmpty)
        #expect(listRecorded() == ["system files.ended Claude ok"])
    }
}
