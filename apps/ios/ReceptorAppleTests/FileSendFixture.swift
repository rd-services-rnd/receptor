import Foundation
import ReceptorCore
import Testing
@testable import Receptor

private struct NoBindClient: DeviceTransferClient {
    struct Refused: Error {}

    func bind(origin: String, url: String, device: DeviceSet.Handle, proof: DeviceTransfer.Proof) async throws -> DeviceTransfer.Link {
        throw Refused()
    }

    func fetch<Saved: Sendable>(
        _ link: DeviceTransfer.Link,
        proof: DeviceTransfer.Proof,
        save: @Sendable (DeviceTransfer.FileInfo, URL) async throws -> Saved
    ) async throws -> Saved {
        throw Refused()
    }
}

struct FixedOriginals: PhotoOriginals {
    let answer: PhotoOriginal
    let access: FakeAccess

    func findAccess() -> IosAccess { access.find() }
    func askAccess() async -> IosAccess { access.ask() }
    func prepare(id: String) async -> PhotoOriginal { answer }
    func findCopy(id: String, version: FileVersion) -> URL? {
        guard case .ready(let url) = answer else {
            return nil
        }
        return url
    }
    func removeCopies(keeping links: [FileLink]) {}
}

struct FileSendFixture {
    let fixture: SharedFilesFixture
    let links: FileLinks
    let references = ActivityReferences.buildInMemory()
    let files: LinkedFiles
    let share: FilesShareProvider
    let receive: FilesReceiveProvider
    let list: FilesLinksProvider

    init(
        photo: PhotoOriginal = .missing,
        access: FakeAccess = FakeAccess(.granted),
        findRefusal: @escaping @Sendable (String) -> IosGateRefusal? = { _ in nil }
    ) throws {
        fixture = try SharedFilesFixture()
        let route = try #require(GatewayRoute.find("0123456789ab.\(String(repeating: "0", count: 32))."))
        links = FileLinks(
            store: FileLinkFileStore(folder: fixture.temporary.folder),
            clock: FixedClock(nowValueMs: SharedFilesFixture.nowMs),
            ids: SystemIds.build(),
            findRefusal: findRefusal,
            isSignedIn: { _ in true },
            onEnd: { [references] in references.endLinks($0) },
            recordFailure: { _ in }
        )
        files = LinkedFiles(roots: fixture.roots, originals: FixedOriginals(answer: photo, access: access))
        let maker = FileLinkMaker(
            links: links,
            sessions: AgentSessions(instanceId: "i"),
            client: NoBindClient(),
            recordInputFailure: { _ in }
        )
        let findAddress: @Sendable () async -> FileLinkAddress? = { FileLinkAddress(origin: "https://mcp.example", route: route) }
        share = FilesShareProvider(
            files: files,
            links: links,
            maker: maker,
            findAddress: findAddress,
            environment: fixture.environment
        )
        receive = FilesReceiveProvider(
            files: UploadedFiles(roots: fixture.roots),
            maker: maker,
            findAddress: findAddress,
            environment: fixture.environment
        )
        list = FilesLinksProvider(links: links, environment: fixture.environment)
    }
}
