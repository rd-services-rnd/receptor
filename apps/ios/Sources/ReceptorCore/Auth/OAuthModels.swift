import Foundation
import ReceptorProtocol

public enum Registration: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
    case unfinished = "UNFINISHED"
    case finished = "FINISHED"
}

public struct OAuthClient: Codable, Sendable, Equatable, Hashable {
    public let clientId: String
    public let clientName: String
    public let redirectUris: [String]
    public let secretHash: String?
    public let createdAt: Int64
    public let metadataDocument: Bool
    public let registration: Registration

    public init(
        clientId: String,
        clientName: String,
        redirectUris: [String],
        secretHash: String? = nil,
        createdAt: Int64,
        metadataDocument: Bool = false,
        registration: Registration = .finished
    ) {
        self.clientId = clientId
        self.clientName = clientName
        self.redirectUris = redirectUris
        self.secretHash = secretHash
        self.createdAt = createdAt
        self.metadataDocument = metadataDocument
        self.registration = registration
    }
}

public struct Connection: Codable, Sendable, Equatable, Hashable {
    public let id: String
    public let clientId: String
    public let clientName: String
    public let redirectUri: String
    public let grant: String
    public let createdAt: Int64
    public let lastUsedAt: Int64
    public let signedInAt: Int64?
    public let name: String
    public let via: String
    public let path: SignInPath

    public init(
        id: String,
        clientId: String,
        clientName: String,
        redirectUri: String,
        grant: String,
        createdAt: Int64,
        lastUsedAt: Int64,
        signedInAt: Int64? = nil,
        name: String? = nil,
        via: String = "",
        path: SignInPath = .unknown
    ) {
        self.id = id
        self.clientId = clientId
        self.clientName = clientName
        self.redirectUri = redirectUri
        self.grant = grant
        self.createdAt = createdAt
        self.lastUsedAt = lastUsedAt
        self.signedInAt = signedInAt
        self.name = name ?? clientName
        self.via = via
        self.path = path
    }

    public var usedAt: Int64? {
        lastUsedAt > createdAt ? lastUsedAt : nil
    }

    public func principal(execMode: ExecMode) -> Principal {
        Principal(
            connectionId: id,
            clientId: clientId,
            clientName: name,
            grant: grant,
            execMode: execMode
        )
    }

    func with(
        clientId: String? = nil,
        clientName: String? = nil,
        redirectUri: String? = nil,
        grant: String? = nil,
        lastUsedAt: Int64? = nil,
        signedInAt: Int64?? = nil,
        name: String? = nil,
        via: String? = nil,
        path: SignInPath? = nil
    ) -> Connection {
        Connection(
            id: id,
            clientId: clientId ?? self.clientId,
            clientName: clientName ?? self.clientName,
            redirectUri: redirectUri ?? self.redirectUri,
            grant: grant ?? self.grant,
            createdAt: createdAt,
            lastUsedAt: lastUsedAt ?? self.lastUsedAt,
            signedInAt: signedInAt ?? self.signedInAt,
            name: name ?? self.name,
            via: via ?? self.via,
            path: path ?? self.path
        )
    }
}

public struct AuthCode: Codable, Sendable, Equatable, Hashable {
    public let codeHash: String
    public let connectionId: String
    public let clientId: String
    public let redirectUri: String
    public let codeChallenge: String
    public let resource: String?
    public let expiresAt: Int64

    public init(
        codeHash: String,
        connectionId: String,
        clientId: String,
        redirectUri: String,
        codeChallenge: String,
        resource: String?,
        expiresAt: Int64
    ) {
        self.codeHash = codeHash
        self.connectionId = connectionId
        self.clientId = clientId
        self.redirectUri = redirectUri
        self.codeChallenge = codeChallenge
        self.resource = resource
        self.expiresAt = expiresAt
    }
}

public struct TokenRecord: Codable, Sendable, Equatable, Hashable {
    public enum Kind: String, CaseIterable, Codable, Sendable, Equatable, Hashable {
        case access = "ACCESS"
        case refresh = "REFRESH"
        case usedRefresh = "USED_REFRESH"
    }

    public let tokenHash: String
    public let kind: Kind
    public let connectionId: String
    public let resource: String
    public let expiresAt: Int64
    public let replay: RefreshReplay?
    public let rotatedFromHash: String?

    public init(
        tokenHash: String,
        kind: Kind,
        connectionId: String,
        resource: String,
        expiresAt: Int64,
        replay: RefreshReplay? = nil,
        rotatedFromHash: String? = nil
    ) {
        self.tokenHash = tokenHash
        self.kind = kind
        self.connectionId = connectionId
        self.resource = resource
        self.expiresAt = expiresAt
        self.replay = replay
        self.rotatedFromHash = rotatedFromHash
    }

    func with(
        kind: Kind? = nil,
        replay: RefreshReplay?? = nil,
        rotatedFromHash: String?? = nil
    ) -> TokenRecord {
        TokenRecord(
            tokenHash: tokenHash,
            kind: kind ?? self.kind,
            connectionId: connectionId,
            resource: resource,
            expiresAt: expiresAt,
            replay: replay ?? self.replay,
            rotatedFromHash: rotatedFromHash ?? self.rotatedFromHash
        )
    }
}

public struct PendingAuthorization: Identifiable, Codable, Sendable, Equatable, Hashable {
    public let phoneName: String?
    public let expiresAtMs: Int64?

    public var deadlineMs: Int64 {
        expiresAtMs ?? createdAt + AuthServer.approvalTimeoutMs
    }

    public let id: String
    public let clientId: String
    public let clientName: String
    public let redirectUri: String
    public let createdAt: Int64
    public let match: MatchNumber
    public let issuer: String
    public let path: SignInPath
    public let isStartedHere: Bool

    public init(
        id: String,
        clientId: String,
        clientName: String,
        redirectUri: String,
        createdAt: Int64,
        match: MatchNumber,
        issuer: String = "",
        path: SignInPath = .unknown,
        phoneName: String? = nil,
        expiresAtMs: Int64? = nil,
        isStartedHere: Bool = false
    ) {
        self.phoneName = phoneName
        self.expiresAtMs = expiresAtMs
        self.id = id
        self.clientId = clientId
        self.clientName = clientName
        self.redirectUri = redirectUri
        self.createdAt = createdAt
        self.match = match
        self.issuer = issuer
        self.path = path
        self.isStartedHere = isStartedHere
    }
}

public struct AuthReply: Codable, Sendable, Equatable, Hashable {
    public let status: Int
    public let body: [String: JsonValue]

    let connectionRef: String?

    public init(status: Int, body: [String: JsonValue], connectionRef: String? = nil) {
        self.connectionRef = connectionRef
        self.status = status
        self.body = body
    }
}

public struct AuthorizeReply: Codable, Sendable, Equatable, Hashable {
    public let kind: String
    public let pendingId: String?
    public let redirect: String?
    public let message: String?
    public let clientName: String?
    public let matchNumber: String?

    public init(
        kind: String,
        pendingId: String? = nil,
        redirect: String? = nil,
        message: String? = nil,
        clientName: String? = nil,
        matchNumber: String? = nil
    ) {
        self.kind = kind
        self.pendingId = pendingId
        self.redirect = redirect
        self.message = message
        self.clientName = clientName
        self.matchNumber = matchNumber
    }
}
