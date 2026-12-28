import Testing
@testable import ReceptorCore

@Suite("Serving a file link") struct FileDownloadGateTests {
    private static func link(_ path: String, connectionId: String = "c1") -> FileLink {
        FileLink(
            token: "token",
            connectionId: connectionId,
            path: path,
            name: "a",
            version: FileVersion(sizeBytes: 1, modifiedMs: 1),
            expiresAtMs: 1,
            isOnce: false
        )
    }

    private static func state(
        device: Set<IosAbility> = [.files, .photos],
        agent: Set<IosAbility> = [.files, .photos],
        pause: OwnerPause = .on,
        agentPause: OwnerPause = .on
    ) -> OwnerState {
        OwnerState(
            hasFinishedWelcome: true,
            pause: pause,
            deviceAbilities: device,
            agents: ["c1": AgentAccess(record: .build(.careful), abilities: agent, pause: agentPause)]
        )
    }

    @Test("A link works only while its agent still has the ability it was made with")
    func abilities() {
        #expect(Self.state().canServeDownload(Self.link("shared/Invoices/a.pdf")))
        #expect(!Self.state(agent: [.photos]).canServeDownload(Self.link("shared/Invoices/a.pdf")))
        #expect(!Self.state(device: [.files]).canServeDownload(Self.link("photos/P1")))
        #expect(Self.state(agent: [.photos]).canServeDownload(Self.link("photos/P1")))
        #expect(!Self.state().canServeDownload(Self.link("files/a.pdf", connectionId: "gone")))
    }

    @Test("A pause holds a link, for everything or for one agent")
    func paused() {
        let link = Self.link("files/a.pdf")
        #expect(!Self.state().isDownloadHeld(link))
        for state in [Self.state(pause: .paused(atMs: 1)), Self.state(agentPause: .paused(atMs: 1))] {
            #expect(state.isDownloadHeld(link))
            #expect(!state.canServeDownload(link))
        }
    }
}
