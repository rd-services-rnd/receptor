import Foundation

public struct FileLinkAddress: Sendable, Equatable {
    public static let noAddressMessage = "This phone has no address a link could point to."

    public let origin: String
    public let route: GatewayRoute

    public init(origin: String, route: GatewayRoute) {
        self.origin = origin
        self.route = route
    }

    static func get(_ address: FileLinkAddress?, ownerName: String) throws -> FileLinkAddress {
        guard let address else {
            throw Reasons.fail(
                .unavailable,
                noAddressMessage,
                hint: "\(ownerName) can set one up in Receptor, under Settings, Receptor address."
            )
        }
        return address
    }
}

public struct ShareableFile: Sendable, Equatable {
    public let path: String
    public let name: String
    public let version: FileVersion

    public init(path: String, name: String, version: FileVersion) {
        self.path = path
        self.name = name
        self.version = version
    }
}

public struct FileLinkMade: Sendable, Equatable {
    public let link: FileLink
    public let url: String
    public let device: DeviceSet.Handle?
}

public struct UploadLinkMade: Sendable, Equatable {
    public let link: UploadLink
    public let url: String
}

public struct FileLinkMaker: Sendable {
    public static let bindFailedMessage = "Couldn't share the file with that device."
    static let bindFailedEvent = "Device file link failed"

    private let links: FileLinks
    private let sessions: AgentSessions
    private let client: any DeviceTransferClient
    private let recordInputFailure: FailureRecorder

    public init(
        links: FileLinks,
        sessions: AgentSessions,
        client: any DeviceTransferClient,
        recordInputFailure: @escaping FailureRecorder
    ) {
        self.links = links
        self.sessions = sessions
        self.client = client
        self.recordInputFailure = recordInputFailure
    }

    public func requireReachable(
        _ input: FilesShareInput,
        address: FileLinkAddress?,
        connectionId: String,
        ownerName: String
    ) throws {
        _ = try FileLinkAddress.get(address, ownerName: ownerName)
        if input.device != nil {
            _ = try getProof(connectionId: connectionId)
        }
    }

    public func make(
        _ input: FilesShareInput,
        file: ShareableFile,
        address: FileLinkAddress?,
        connectionId: String,
        ownerName: String,
        clientName: String
    ) async throws -> FileLinkMade {
        let address = try FileLinkAddress.get(address, ownerName: ownerName)
        let proof = input.device == nil ? nil : try getProof(connectionId: connectionId)
        let link: FileLink
        do {
            link = try links.create(NewFileLink(
                connectionId: connectionId,
                path: file.path,
                name: file.name,
                version: file.version,
                ttlMs: input.terms.ttlMs,
                isOnce: input.terms.isOnce
            ))
        } catch let refusal as IosGateRefusal {
            throw refusal.buildFailure(ownerName: ownerName, clientName: clientName)
        }
        let url = link.buildUrl(origin: address.origin, route: address.route)
        guard let device = input.device, let proof else {
            return FileLinkMade(link: link, url: url, device: nil)
        }
        let bound: DeviceTransfer.Link
        do {
            bound = try await client.bind(origin: address.origin, url: url, device: device, proof: proof)
        } catch {
            recordInputFailure(Self.bindFailedEvent)
            _ = try links.revoke(.id(prefix: link.token), connectionId: connectionId, by: .agent)
            throw Reasons.fail(.unavailable, Self.bindFailedMessage)
        }
        guard !links.isEnded(link) else {
            throw links.findRefusal(connectionId)?.buildFailure(ownerName: ownerName, clientName: clientName)
                ?? Reasons.fail(.unavailable, Self.bindFailedMessage)
        }
        return FileLinkMade(link: link, url: bound.url, device: device)
    }

    public func makeUpload(
        _ input: FilesReceiveInput,
        address: FileLinkAddress?,
        connectionId: String,
        ownerName: String,
        clientName: String
    ) throws -> UploadLinkMade {
        let address = try FileLinkAddress.get(address, ownerName: ownerName)
        do {
            let link = try links.createUpload(NewUploadLink(
                connectionId: connectionId,
                folder: input.folder,
                maxBytes: input.maxBytes,
                ttlMs: input.ttlMs
            ))
            return UploadLinkMade(link: link, url: link.buildUrl(address))
        } catch let refusal as IosGateRefusal {
            throw refusal.buildFailure(ownerName: ownerName, clientName: clientName)
        }
    }

    private func getProof(connectionId: String) throws -> DeviceTransfer.Proof {
        guard let proof = sessions.findTransferProof(connectionId: connectionId) else {
            throw Reasons.fail(.unavailable, FilesFetchRun.throughSetMessage)
        }
        return proof
    }
}
