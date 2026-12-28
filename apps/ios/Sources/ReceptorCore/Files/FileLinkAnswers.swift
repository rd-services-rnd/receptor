import Foundation

public struct OpenedFile: Sendable {
    public let contentType: String
    public let version: FileVersion
    public let chunks: AsyncThrowingStream<Data, any Error>

    public init(contentType: String, version: FileVersion, chunks: AsyncThrowingStream<Data, any Error>) {
        self.contentType = contentType
        self.version = version
        self.chunks = chunks
    }
}

public struct FileLinkPorts: Sendable {
    public let isHeld: @Sendable (FileLink) -> Bool
    public let canServe: @Sendable (FileLink) -> Bool
    public let open: @Sendable (FileLink) async -> OpenedFile?
    public let recordDownload: @Sendable (FileLink, _ outcome: String) -> Void
    public let recordHeldDownload: @Sendable (FileLink) -> Void
    public let askToKeepOpen: @Sendable (FileLink) async -> Void

    public init(
        isHeld: @escaping @Sendable (FileLink) -> Bool,
        canServe: @escaping @Sendable (FileLink) -> Bool,
        open: @escaping @Sendable (FileLink) async -> OpenedFile?,
        recordDownload: @escaping @Sendable (FileLink, _ outcome: String) -> Void,
        recordHeldDownload: @escaping @Sendable (FileLink) -> Void,
        askToKeepOpen: @escaping @Sendable (FileLink) async -> Void
    ) {
        self.isHeld = isHeld
        self.canServe = canServe
        self.open = open
        self.recordDownload = recordDownload
        self.recordHeldDownload = recordHeldDownload
        self.askToKeepOpen = askToKeepOpen
    }
}

public struct FileLinkAnswers: Sendable {
    public static let goneStatus = 404
    public static let missingStatus = 410
    public static let goneText = "This link has expired or never existed.\n"
    public static let missingText = "The shared file is no longer there.\n"
    public static let pageTitle = "Can't open this link"
    public static let pageMessage = "Ask the person who sent it for a new one."
    public static let cutOffOutcome = "failed"
    static let acceptHeader = "accept"
    static let dispositionHeader = "content-disposition"
    static let contentTypeHeader = "content-type"
    static let htmlAccept = "text/html"

    private let links: FileLinks
    private let downloads: RunningDownloads
    private let ports: FileLinkPorts

    public init(links: FileLinks, downloads: RunningDownloads, ports: FileLinkPorts) {
        self.links = links
        self.downloads = downloads
        self.ports = ports
    }

    public func answerDownload(token: String, exchange: GatewayExchange) async throws {
        guard let link = links.findDownloadable(token: token) else {
            return try await answerGone(exchange, status: Self.goneStatus, text: Self.goneText)
        }
        if ports.isHeld(link) {
            ports.recordHeldDownload(link)
            return try await answerGone(exchange, status: Self.goneStatus, text: Self.goneText)
        }
        guard ports.canServe(link) else {
            return try await answerGone(exchange, status: Self.goneStatus, text: Self.goneText)
        }
        guard let file = await ports.open(link), file.version == link.version else {
            return try await answerGone(exchange, status: Self.missingStatus, text: Self.missingText)
        }
        guard links.claim(token: token) else {
            return try await answerGone(exchange, status: Self.goneStatus, text: Self.goneText)
        }
        ports.recordDownload(link, AuditLog.okOutcome)
        if SendEstimate.isTooBigForOneWake(sizeBytes: link.version.sizeBytes) {
            await ports.askToKeepOpen(link)
        }
        do {
            try await downloads.run(link) {
                guard !links.isEnded(link), !ports.isHeld(link), ports.canServe(link) else {
                    throw GatewayReplyCutOff()
                }
                try await exchange.respondBinaryStream(
                    headers: Self.buildHeaders(link, contentType: file.contentType),
                    sizeBytes: file.version.sizeBytes,
                    chunks: file.chunks
                )
            }
            links.finish(link, isSent: true)
        } catch {
            links.finish(link, isSent: false)
            ports.recordDownload(link, Self.cutOffOutcome)
            throw error
        }
    }

    static func buildHeaders(_ link: FileLink, contentType: String) -> [String: String] {
        [
            contentTypeHeader: contentType,
            dispositionHeader: "attachment; filename*=UTF-8''\(PathSegment.encode(link.name))",
        ]
    }

    private func answerGone(_ exchange: GatewayExchange, status: Int, text: String) async throws {
        guard exchange.findHeader(Self.acceptHeader)?.contains(Self.htmlAccept) == true else {
            let type = GatewayHttpReplyConstants.textContentType
            return try await exchange.respond(.text(status: status, contentType: type, body: text))
        }
        let page = PhoneHttpPage.build(status: status, title: Self.pageTitle, bodyHtml: PhoneHttpPage.escape(Self.pageMessage))
        try await exchange.respond(PhoneHttpGatewayHandler.toGatewayReply(page))
    }
}
