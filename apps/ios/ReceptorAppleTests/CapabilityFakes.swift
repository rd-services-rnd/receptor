import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct FixedClock: Clock {
    let nowValueMs: Int64

    func nowMs() -> Int64 {
        nowValueMs
    }
}

final class MemoryOutputFiles: OutputFiles, @unchecked Sendable {
    private let lock = NSLock()
    private var written: [String: Data] = [:]

    func requireWritable(_ path: String) throws {}

    func write(_ data: Data, to path: String) throws -> String {
        let named = path.hasPrefix("out/") ? path : "out/" + path
        lock.withLock { written[named] = data }
        return named
    }

    func stagePhoto(_ data: Data, to path: String) throws -> StagedPhoto {
        let named = path.hasPrefix("out/") ? path : "out/" + path
        return StagedPhoto(path: named, temporary: nil) { accept in
            guard accept() else { return false }
            _ = try self.write(data, to: named)
            return true
        }
    }

    func writeHealth(_ data: Data, named name: String) throws -> String {
        try write(data, to: "out/health/\(name)")
    }

    func copy(_ source: URL, to path: String) throws -> String {
        try write(Data(contentsOf: source), to: path)
    }

    func scoped(to connectionId: String) throws -> any OutputFiles {
        self
    }

    func find(_ path: String) -> Data? {
        lock.withLock { written[path] }
    }

    var paths: [String] {
        lock.withLock { written.keys.sorted() }
    }
}

final class FakeAccess: @unchecked Sendable {
    private let lock = NSLock()
    private var access: IosAccess
    private let afterAsk: IosAccess
    private let onAsk: @Sendable () -> Void
    private var asks = 0

    init(_ access: IosAccess, afterAsk: IosAccess? = nil, onAsk: @escaping @Sendable () -> Void = {}) {
        self.onAsk = onAsk
        self.access = access
        self.afterAsk = afterAsk ?? access
    }

    var askCount: Int {
        lock.withLock { asks }
    }

    func find() -> IosAccess {
        lock.withLock { access }
    }

    func returnToNotAsked() {
        lock.withLock { access = .notAsked }
    }

    func ask() -> IosAccess {
        onAsk()
        return lock.withLock {
            asks += 1
            access = afterAsk
            return access
        }
    }
}

enum CapabilityFixture {
    static let nowMs: Int64 = 1_765_700_000_000
    static let caller = CommandCaller(connectionId: "c1", agentName: "Claude", deadline: CallDeadline(arrivedAtMs: nowMs))

    static func buildEnvironment(files: any OutputFiles = MemoryOutputFiles()) -> CommandEnvironment {
        CommandEnvironment(files: files, clock: FixedClock(nowValueMs: nowMs), timeZone: .gmt)
    }

    static func parse(_ line: String) throws -> IosCommandCall {
        try IosCommandCall.parse(argv: line.split(separator: " ").map(String.init))
    }

    static func run(_ provider: any CapabilityProvider, _ argv: [String], caller: CommandCaller = caller) async throws -> CommandOutcome {
        await provider.run(try IosCommandCall.parse(argv: argv), caller: caller)
    }

    static func run(_ provider: any CapabilityProvider, _ line: String, caller: CommandCaller = caller) async throws -> CommandOutcome {
        await provider.run(try parse(line), caller: caller)
    }
}

final class RecordingAsker: OwnerAsking, @unchecked Sendable {
    private let lock = NSLock()
    private let answer: CommandFailure?
    private let onAsk: @Sendable () -> Void
    private var asked: [String] = []
    private var recorded: [String] = []
    private var askedSubjects: [AskSubject] = []
    private var shown: [ChangePreview] = []

    init(answer: CommandFailure?, onAsk: @escaping @Sendable () -> Void = {}) {
        self.answer = answer
        self.onAsk = onAsk
    }

    var lines: [String] {
        lock.withLock { asked }
    }

    var auditLines: [String] {
        lock.withLock { recorded }
    }

    var sends: [AskedSend] {
        lock.withLock { askedSubjects }.compactMap { subject in
            if case .send(let send) = subject { send } else { nil }
        }
    }

    var changes: [ChangePreview] {
        lock.withLock { shown }
    }

    func ask(_ question: OwnerQuestion, caller: CommandCaller) async -> CommandFailure? {
        lock.withLock {
            asked.append(question.requestLine)
            recorded.append(question.auditLine)
            askedSubjects += [question.subject].compactMap { $0 }
            shown += [question.change].compactMap { $0 }
        }
        onAsk()
        return answer
    }
}
