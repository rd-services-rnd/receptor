import Foundation

public struct GatewayReads: Sendable, Equatable {
    public let instanceId: String
    public let localReads: Int64
    public let hasRunningJob: Bool

    public init(instanceId: String, localReads: Int64, hasRunningJob: Bool) {
        self.instanceId = instanceId
        self.localReads = localReads
        self.hasRunningJob = hasRunningJob
    }

    public func hasReadSince(_ start: GatewayReads) -> Bool {
        instanceId != start.instanceId || start.hasRunningJob || hasRunningJob || localReads != start.localReads
    }

    public static func markSourceAndRead(
        sessions: AgentSessions,
        connectionId: String,
        source: DeviceSet.Handle?,
        proof: DeviceTransfer.Proof?
    ) -> GatewayReads {
        if let source {
            sessions.mark(connectionId: connectionId, taint: .otherDevice(source))
        }
        if let proof {
            sessions.saveTransferProof(proof, connectionId: connectionId)
        }
        return GatewayReads(
            instanceId: sessions.instanceId,
            localReads: sessions.countLocalReads(connectionId: connectionId),
            hasRunningJob: false
        )
    }
}
