import Foundation

public struct FilesFetched: Sendable, Equatable {
    public let path: String
    public let source: DeviceSet.Handle

    public init(path: String, source: DeviceSet.Handle) {
        self.path = path
        self.source = source
    }
}

public struct FilesFetchRun: Sendable {
    public typealias SaveNewFile = @Sendable (URL, String) throws -> String
    public typealias RecordFetch = @Sendable (_ source: String, _ outcome: String, _ savedPath: String?) -> Void

    public static let throughSetMessage = "Use this command through the device set."
    public static let downloadFailedMessage = "Couldn't download the file."
    public static let failedOutcome = "failed"
    static let downloadFailedEvent = "Device download failed"

    private let sessions: AgentSessions
    private let client: any DeviceTransferClient
    private let recordInputFailure: FailureRecorder

    public init(sessions: AgentSessions, client: any DeviceTransferClient, recordInputFailure: @escaping FailureRecorder) {
        self.sessions = sessions
        self.client = client
        self.recordInputFailure = recordInputFailure
    }

    public func run(
        _ input: FilesFetchInput,
        connectionId: String,
        saveNewFile: @escaping SaveNewFile,
        recordFetch: @escaping RecordFetch
    ) async throws -> FilesFetched {
        guard let proof = sessions.findTransferProof(connectionId: connectionId) else {
            throw Reasons.fail(.unavailable, Self.throughSetMessage)
        }
        let sessions = self.sessions
        do {
            return try await client.fetch(input.link, proof: proof) { info, file in
                let source = info.source.value
                sessions.mark(connectionId: connectionId, taint: .viewedFile)
                do {
                    let path = try saveNewFile(file, input.buildFilePath(name: info.name))
                    recordFetch(source, AuditLog.okOutcome, path)
                    return FilesFetched(path: path, source: info.source)
                } catch {
                    recordFetch(source, Self.failedOutcome, nil)
                    throw error
                }
            }
        } catch let failure as CommandFailure {
            throw failure
        } catch {
            recordInputFailure(Self.downloadFailedEvent)
            throw Reasons.fail(.unavailable, Self.downloadFailedMessage)
        }
    }
}
