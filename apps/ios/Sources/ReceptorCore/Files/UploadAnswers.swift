import Foundation

public struct ReceivedFile: Sendable, Equatable {
    public let name: UploadName
    public let bytes: Data
}

public struct SavedUpload: Sendable, Equatable {
    public let name: String
    public let path: String

    public init(name: String, path: String) {
        self.name = name
        self.path = path
    }
}

public struct UploadPorts: Sendable {
    public let canReceive: @Sendable (UploadLink) -> Bool
    public let save: @Sendable ([ReceivedFile], UploadLink) throws -> [SavedUpload]
    public let discard: @Sendable ([SavedUpload], UploadLink) -> Void
    public let recordUpload: @Sendable (SavedUpload, UploadLink) -> Void

    public init(
        canReceive: @escaping @Sendable (UploadLink) -> Bool,
        save: @escaping @Sendable ([ReceivedFile], UploadLink) throws -> [SavedUpload],
        discard: @escaping @Sendable ([SavedUpload], UploadLink) -> Void,
        recordUpload: @escaping @Sendable (SavedUpload, UploadLink) -> Void
    ) {
        self.canReceive = canReceive
        self.save = save
        self.discard = discard
        self.recordUpload = recordUpload
    }
}

public struct UploadAnswers: Sendable {
    static let goneText = "This upload link has expired or has been used.\n"
    static let noFileText = "No file in the request.\n"
    static let maxFiles = 100
    static let tooManyText = "An upload can hold up to \(maxFiles) files.\n"
    static let nameQuery = "name"
    private static let okStatus = 200
    private static let badRequestStatus = 400
    private static let goneStatus = 404

    private enum Reading {
        case files([ReceivedFile])
        case refused(status: Int, text: String)
    }

    private let links: FileLinks
    private let clock: any Clock
    private let ports: UploadPorts

    public init(links: FileLinks, clock: any Clock, ports: UploadPorts) {
        self.links = links
        self.clock = clock
        self.ports = ports
    }

    public func answerPage(token: String, exchange: GatewayExchange) async throws {
        guard findOpenLink(token) != nil else {
            return try await respond(exchange, status: Self.goneStatus, text: Self.goneText)
        }
        try await exchange.respond(.empty(status: Self.okStatus))
    }

    public func answerUpload(token: String, name: String?, exchange: GatewayExchange) async throws {
        guard let link = findOpenLink(token) else {
            return try await respond(exchange, status: Self.goneStatus, text: Self.goneText)
        }
        switch readFiles(exchange, pathName: name, maxBytes: link.maxBytes) {
        case .refused(let status, let text):
            try await respond(exchange, status: status, text: text)
        case .files(let files):
            let saved = try ports.save(files, link)
            guard links.claimUpload(link) else {
                ports.discard(saved, link)
                return try await respond(exchange, status: Self.goneStatus, text: Self.goneText)
            }
            for upload in saved {
                ports.recordUpload(upload, link)
            }
            try await respond(exchange, status: Self.okStatus, text: "ok \(saved.map(\.name).joined(separator: " "))\n")
        }
    }

    private func findOpenLink(_ token: String) -> UploadLink? {
        links.findUploadable(token: token).flatMap { ports.canReceive($0) ? $0 : nil }
    }

    private func readFiles(_ exchange: GatewayExchange, pathName: String?, maxBytes: Int64) -> Reading {
        let files = listFiles(exchange, pathName: pathName)
        guard !files.isEmpty else {
            return .refused(status: Self.badRequestStatus, text: Self.noFileText)
        }
        guard files.count <= Self.maxFiles else {
            return .refused(status: Self.badRequestStatus, text: Self.tooManyText)
        }
        guard files.reduce(0, { $0 + Int64($1.bytes.count) }) <= maxBytes else {
            return .refused(status: PhoneHttpResponse.tooLargeStatus, text: Self.buildTooLargeText(maxBytes: maxBytes))
        }
        return .files(files)
    }

    private func listFiles(_ exchange: GatewayExchange, pathName: String?) -> [ReceivedFile] {
        let body = exchange.receiveRawBody()
        let nowMs = clock.nowMs()
        guard let type = exchange.findHeader(PhoneHttpResponse.contentTypeHeader), MultipartForm.isForm(contentType: type) else {
            let name = pathName ?? exchange.queryParameters()[Self.nameQuery]
            return [ReceivedFile(name: .parse(name, nowMs: nowMs), bytes: body)]
        }
        let form = MultipartForm.find(contentType: type, body: body)
        return (form?.files ?? []).map { ReceivedFile(name: .parse($0.name, nowMs: nowMs), bytes: $0.bytes) }
    }

    static func buildTooLargeText(maxBytes: Int64) -> String {
        "The upload is larger than \(UploadLimit.toMegabytes(maxBytes)) MB.\n"
    }

    private func respond(_ exchange: GatewayExchange, status: Int, text: String) async throws {
        try await exchange.respond(.text(status: status, contentType: GatewayHttpReplyConstants.textContentType, body: text))
    }
}
