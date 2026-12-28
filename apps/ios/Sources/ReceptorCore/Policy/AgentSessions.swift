import Foundation

public final class AgentSessions: @unchecked Sendable {
    public let instanceId: String

    private let lock = NSLock()
    private var states: [String: AgentSession] = [:]

    public init(instanceId: String) {
        self.instanceId = instanceId
    }

    public func forget(connectionId: String) {
        lock.withLock { states[connectionId] = nil }
    }

    public func mark(connectionId: String, taint: Taint) {
        lock.withLock {
            var state = states[connectionId] ?? AgentSession()
            state.lastTaint = taint
            if taint.isLocalRead {
                state.localReads += 1
            }
            state.untrustedReads += 1
            states[connectionId] = state
        }
    }

    public func saveTransferProof(_ proof: DeviceTransfer.Proof, connectionId: String) {
        lock.withLock {
            var state = states[connectionId] ?? AgentSession()
            state.transferProof = proof
            states[connectionId] = state
        }
    }

    public func findTransferProof(connectionId: String) -> DeviceTransfer.Proof? {
        lock.withLock { states[connectionId]?.transferProof }
    }

    public func countLocalReads(connectionId: String) -> Int64 {
        lock.withLock { states[connectionId]?.localReads ?? 0 }
    }

    public func isTainted(connectionId: String) -> Bool {
        lock.withLock { (states[connectionId]?.untrustedReads ?? 0) > 0 }
    }

    public func findWarning(connectionId: String, clientName: String) -> String? {
        lock.withLock { states[connectionId]?.lastTaint?.buildWarning(clientName: clientName) }
    }
}

private struct AgentSession {
    var lastTaint: Taint?
    var localReads: Int64 = 0
    var untrustedReads: Int64 = 0
    var transferProof: DeviceTransfer.Proof?
}
