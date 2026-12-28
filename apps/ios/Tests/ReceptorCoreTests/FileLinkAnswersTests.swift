import Foundation
import Testing
@testable import ReceptorCore

@Suite("File link downloads") struct FileLinkAnswersTests {
    private let fixture = FileLinkFixture()
    private let downloads = RunningDownloads()

    private func buildAnswers(
        isHeld: Bool = false,
        canServe: @escaping @Sendable () -> Bool = { true },
        onAskToKeepOpen: @escaping @Sendable () -> Void = {},
        file: OpenedFile? = Self.buildFile("hello")
    ) -> FileLinkAnswers {
        let log = fixture.log
        return FileLinkAnswers(links: fixture.links, downloads: downloads, ports: FileLinkPorts(
            isHeld: { _ in isHeld },
            canServe: { _ in canServe() },
            open: { _ in file },
            recordDownload: { link, outcome in log.append("download \(link.path) \(outcome)") },
            recordHeldDownload: { link in log.append("held \(link.connectionId)") },
            askToKeepOpen: { link in
                log.append("keep open \(link.name)")
                onAskToKeepOpen()
            }
        ))
    }

    private static func buildFile(_ text: String, promisedBytes: Int64 = 5, modifiedMs: Int64 = 7) -> OpenedFile {
        OpenedFile(
            contentType: "text/plain",
            version: FileVersion(sizeBytes: promisedBytes, modifiedMs: modifiedMs),
            chunks: AsyncThrowingStream { continuation in
                continuation.yield(Data(text.utf8))
                continuation.finish()
            }
        )
    }

    private func serve(_ answers: FileLinkAnswers, token: String, accept: String? = nil) async throws -> ServedDownload {
        try await ServedDownload.serve(answers, token: token, accept: accept)
    }

    @Test("A download sends the whole file with its name, type and length, and is recorded")
    func wholeFile() async throws {
        let link = try fixture.create(name: "naïve.txt")
        let served = try await serve(buildAnswers(), token: link.token)
        #expect(served.head["status"]?.intValue == 200)
        #expect(served.head["headers"]?.objectValue == [
            "content-type": .string("text/plain"),
            "content-length": .string("5"),
            "content-disposition": .string("attachment; filename*=UTF-8''na%C3%AFve.txt"),
        ])
        #expect(served.bytes == Data("hello".utf8))
        #expect(served.hasNormalEnd)
        #expect(fixture.log.list() == ["download files/naïve.txt ok"])
        #expect(fixture.links.findDownloadable(token: link.token) == link)
    }

    @Test("A file that ends early is cut off, recorded as failed and doesn't use up a once link")
    func cutOff() async throws {
        let link = try fixture.create(isOnce: true)
        let served = try await serve(buildAnswers(file: Self.buildFile("hel")), token: link.token)
        #expect(served.isCutOff)
        #expect(!served.hasNormalEnd)
        #expect(fixture.log.list() == ["download files/a.txt ok", "download files/a.txt failed"])
        #expect(try await serve(buildAnswers(), token: link.token).hasNormalEnd)
        #expect(try await serve(buildAnswers(), token: link.token).head["status"]?.intValue == 404)
    }

    @Test("A paused agent's link answers as if it never existed, and the refusal is recorded")
    func held() async throws {
        let link = try fixture.create()
        let served = try await serve(buildAnswers(isHeld: true), token: link.token)
        #expect(served.head["status"]?.intValue == 404)
        #expect(served.text == "This link has expired or never existed.\n")
        #expect(fixture.log.list() == ["held c1"])
    }

    @Test("A link stops when its file is no longer shared")
    func noLongerShared() async throws {
        let link = try fixture.create()
        #expect(try await serve(buildAnswers(canServe: { false }), token: link.token).head["status"]?.intValue == 404)
        #expect(fixture.log.list().isEmpty)
    }

    @Test("A missing file, or one that changed since the owner approved it, is gone and keeps a once link")
    func missingOrChanged() async throws {
        let link = try fixture.create(isOnce: true)
        for file in [nil, Self.buildFile("hello", modifiedMs: 8), Self.buildFile("hello!", promisedBytes: 6)] {
            let served = try await serve(buildAnswers(file: file), token: link.token)
            #expect(served.head["status"]?.intValue == 410)
            #expect(served.text == "The shared file is no longer there.\n")
        }
        #expect(fixture.links.findDownloadable(token: link.token) == link)
        #expect(fixture.log.list().isEmpty)
    }

    @Test("A browser gets a page when the link is gone")
    func browserPage() async throws {
        let served = try await serve(buildAnswers(), token: "unknown", accept: "text/html,*/*")
        #expect(served.head["status"]?.intValue == 404)
        #expect(served.text.contains("<h1>Can&#39;t open this link</h1>"))
        #expect(served.text.contains("Ask the person who sent it for a new one."))
    }

    private static func buildOpenEndedFile(onFirstChunk: @escaping @Sendable () -> Void) -> OpenedFile {
        let (chunks, sink) = AsyncThrowingStream.makeStream(of: Data.self, throwing: (any Error).self)
        sink.yield(Data("hel".utf8))
        onFirstChunk()
        return OpenedFile(contentType: "text/plain", version: FileVersion(sizeBytes: 5, modifiedMs: 7), chunks: chunks)
    }

    @Test("Stopping an agent's downloads cuts off its running one, keeps a once link and leaves other agents alone", .timeLimit(.minutes(1)))
    func stopped() async throws {
        let mine = try fixture.create(isOnce: true)
        let other = try fixture.create(connectionId: "c2", name: "b.txt")
        let downloads = self.downloads
        let running = Task {
            try await serve(buildAnswers(file: Self.buildOpenEndedFile {}), token: mine.token)
        }
        while !fixture.log.list().contains("download files/a.txt ok") {
            await Task.yield()
        }
        downloads.stop { $0.connectionId == "c2" }
        #expect(try await serve(buildAnswers(), token: other.token).hasNormalEnd)
        let stopping = Task {
            while !Task.isCancelled {
                downloads.stop { $0.connectionId == "c1" }
                await Task.yield()
            }
        }
        let served = try await running.value
        stopping.cancel()
        #expect(served.isCutOff)
        #expect(!served.hasNormalEnd)
        #expect(fixture.log.list().filter { $0.contains("a.txt") } == ["download files/a.txt ok", "download files/a.txt failed"])
        #expect(fixture.links.findDownloadable(token: mine.token) == mine)
    }

    @Test("An agent paused, or a link ended, just before the first byte sends nothing", arguments: [true, false])
    func stoppedBeforeTheFirstByte(isPaused: Bool) async throws {
        let sizeBytes = SendEstimate.oneWakeBytes + 1
        let link = try fixture.create(sizeBytes: sizeBytes)
        let links = fixture.links
        let log = fixture.log
        let answers = buildAnswers(
            canServe: { !(isPaused && log.list().contains("keep open a.txt")) },
            onAskToKeepOpen: { if !isPaused { links.endAll(connectionId: "c1") } },
            file: Self.buildFile("hello", promisedBytes: sizeBytes)
        )
        let served = try await serve(answers, token: link.token)
        #expect(served.isCutOff)
        #expect(served.head.isEmpty)
        #expect(served.bytes.isEmpty)
        #expect(log.list().last == "download files/a.txt failed")
    }

    @Test("A file too big for one wake asks the owner to keep Receptor open")
    func bigFile() async throws {
        let sizeBytes = SendEstimate.oneWakeBytes + 1
        let link = try fixture.create(sizeBytes: sizeBytes)
        let served = try await serve(buildAnswers(file: Self.buildFile("hello", promisedBytes: sizeBytes)), token: link.token)
        #expect(served.isCutOff)
        #expect(fixture.log.list().contains("keep open a.txt"))
        #expect(!SendEstimate.isTooBigForOneWake(sizeBytes: SendEstimate.oneWakeBytes))
    }
}
