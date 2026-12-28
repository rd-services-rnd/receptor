import Foundation

public actor GatewayExchange {
    public nonisolated let request: GatewayInput.Request
    public nonisolated let credit: ReplyCredit
    public private(set) var hasStartedReply = false
    public nonisolated let uploadLimitBytes = GatewayBodyLimit.gatewayUpload.maxBytes

    private let confirm: (@Sendable () async -> Bool)?
    private let send: @Sendable (GatewayFrame) async throws -> Void
    private var isSending = false
    private var sendWaiters: [CheckedContinuation<Void, Never>] = []
    private var readReport: (@Sendable () -> Bool)?

    public init(
        request: GatewayInput.Request,
        credit: ReplyCredit = ReplyCredit(),
        confirm: (@Sendable () async -> Bool)? = nil,
        send: @escaping @Sendable (GatewayFrame) async throws -> Void
    ) {
        self.request = request
        self.confirm = confirm
        self.credit = credit
        self.send = send
    }

    public func beginDeviceCall(principal: Principal, sessions: AgentSessions) {
        guard case .member(let source, let proof) = request.call else {
            return
        }
        let connectionId = principal.connectionId
        let start = GatewayReads.markSourceAndRead(sessions: sessions, connectionId: connectionId, source: source, proof: proof)
        readReport = {
            GatewayReads.markSourceAndRead(sessions: sessions, connectionId: connectionId, source: nil, proof: nil)
                .hasReadSince(start)
        }
    }

    public nonisolated func findHeader(_ name: String) -> String? {
        request.findHeader(name)
    }

    public nonisolated func queryParameters() -> [String: String] {
        request.query
    }

    public nonisolated func declaredBodyBytes() -> Int64? {
        findHeader("content-length").flatMap(Int64.init)
    }

    public nonisolated func receiveRawBody() -> Data {
        request.body.toData()
    }

    public nonisolated func receiveBody(limit: GatewayBodyLimit) -> GatewayReceivedBody {
        if request.body.sizeBytes > limit.maxBytes {
            return .tooLarge
        }
        return .text(request.body.toText())
    }

    public func respond(_ reply: GatewayHttpReply) async throws {
        switch reply {
        case .json(let status, let body, let headers):
            let data = try JsonValue.object(body).toJsonData()
            let text = String(decoding: data, as: UTF8.self)
            var merged = toFrameHeaders(headers)
            merged["content-type"] = GatewayHttpReplyConstants.jsonContentType
            try await sendWhole(status: status, headers: merged, body: text)
        case .text(let status, let contentType, let body, let headers):
            var merged = toFrameHeaders(headers)
            merged["content-type"] = contentType
            try await sendWhole(status: status, headers: merged, body: body)
        case .redirect(let location):
            try await sendWhole(status: 302, headers: ["location": location], body: "")
        case .empty(let status):
            try await sendWhole(status: status, headers: [:], body: "")
        case .tooLarge:
            try await sendWhole(
                status: 413,
                headers: ["content-type": GatewayHttpReplyConstants.textContentType],
                body: GatewayHttpReplyConstants.tooLargeText
            )
        }
    }

    public func respondEventStream(
        _ write: @Sendable (@escaping @Sendable ([String: JsonValue]) async throws -> Void) async throws -> Void
    ) async throws {
        try await sendInReply {
            try await sendText(
                GatewayReply.buildHead(
                    id: request.id,
                    status: 200,
                    headers: [
                        "content-type": GatewayHttpReplyConstants.eventStreamContentType,
                        "cache-control": GatewayHttpReplyConstants.eventStreamCacheControl,
                    ]
                )
            )
            RequestHistory.current?.started(status: 200)
        }
        try await write { json in
            let message = try formatEventStreamMessage(json)
            try await self.sendInReply {
                try await self.sendBodyText(message)
            }
        }
        try await sendInReply {
            try await sendEnd()
        }
    }

    public func respondBinaryStream(
        headers: [String: String],
        sizeBytes: Int64,
        chunks: AsyncThrowingStream<Data, any Error>
    ) async throws {
        var head = toFrameHeaders(headers)
        head[GatewayHttpReplyConstants.contentLengthHeader] = String(sizeBytes)
        try await sendInReply {
            try await sendText(
                GatewayReply.buildHead(
                    id: request.id,
                    status: 200,
                    headers: head
                )
            )
            RequestHistory.current?.started(status: 200)
        }
        var sentBytes: Int64 = 0
        for try await chunk in chunks {
            try Task.checkCancellation()
            sentBytes += Int64(chunk.count)
            guard sentBytes <= sizeBytes else {
                throw GatewayReplyCutOff()
            }
            var offset = chunk.startIndex
            while offset < chunk.endIndex {
                try Task.checkCancellation()
                let nextEnd = chunk.index(
                    offset,
                    offsetBy: GatewayReply.maxBinaryChunkBytes,
                    limitedBy: chunk.endIndex
                ) ?? chunk.endIndex
                let piece = Data(chunk[offset..<nextEnd])
                try await sendInReply {
                    try await sendBodyBytes(piece)
                }
                offset = nextEnd
            }
        }
        try Task.checkCancellation()
        guard sentBytes == sizeBytes else {
            throw GatewayReplyCutOff()
        }
        try await sendInReply {
            try await sendEnd()
        }
    }

    public func respondFailed() async throws {
        if hasStartedReply {
            try await sendInReply {
                try await sendEnd(failed: true)
            }
        } else {
            try await sendWhole(
                status: 500,
                headers: ["content-type": GatewayHttpReplyConstants.textContentType],
                body: GatewayHttpReplyConstants.failedText
            )
        }
    }

    private func sendWhole(status: Int, headers: [String: String], body: String) async throws {
        try await sendInReply {
            try await sendText(GatewayReply.buildHead(id: request.id, status: status, headers: headers))
            RequestHistory.current?.started(status: status)
            try await sendBodyText(body)
            try await sendEnd()
        }
    }

    private func sendInReply(_ operation: () async throws -> Void) async throws {
        if isSending {
            await withCheckedContinuation { continuation in
                sendWaiters.append(continuation)
            }
        } else {
            isSending = true
        }
        defer {
            if sendWaiters.isEmpty {
                isSending = false
            } else {
                let next = sendWaiters.removeFirst()
                next.resume()
            }
        }
        hasStartedReply = true
        try await operation()
    }

    private func sendEnd(failed: Bool = false) async throws {
        try await sendText(GatewayReply.buildEnd(id: request.id, isFailed: failed, readUntrusted: failed ? nil : readReport?()))
        let ended = ContinuousClock.now
        RequestHistory.current?.finish(failed: failed)
        if let confirm {
            let confirmed = await confirm()
            RequestHistory.current?.recordConfirmation(confirmed, afterMs: ended.elapsedMs)
        }
    }

    private func sendText(_ frame: String) async throws {
        try await send(.text(frame))
    }

    private func sendBodyText(_ body: String) async throws {
        for data in GatewayReply.splitIntoChunks(body) {
            try await credit.takeText(data)
            try await sendText(GatewayReply.buildChunk(id: request.id, data: data))
        }
    }

    private func sendBodyBytes(_ bytes: Data) async throws {
        try await credit.take(Int64(bytes.count))
        try await send(.binary(try GatewayReply.buildBinaryChunk(id: request.id, bytes: bytes)))
    }

    private func toFrameHeaders(_ headers: [String: String]) -> [String: String] {
        var lowered: [String: String] = [:]
        for (key, value) in headers {
            lowered[key.lowercased()] = value
        }
        return lowered
    }
}
