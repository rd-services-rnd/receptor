import Foundation

public final class McpServer: Sendable {
    private static let defaultLegacyVersion = "2025-03-26"
    private static let cacheTtlMs: Int64 = 3_600_000

    private let host: any ToolHost
    private let instructions: String
    let recordInputFailure: @Sendable (String) -> Void
    private let serverInfo: [String: JsonValue]

    public init(
        host: any ToolHost,
        serverName: String,
        serverVersion: String,
        instructions: String,
        recordInputFailure: @escaping @Sendable (String) -> Void
    ) {
        self.host = host
        self.instructions = instructions
        self.recordInputFailure = recordInputFailure
        self.serverInfo = [
            "name": .string(serverName),
            "version": .string(serverVersion),
        ]
    }

    public func parse(body: String, header: (String) -> String?) -> Parsed {
        let element: JsonValue
        do {
            element = try JsonValue.parseData(Data(body.utf8))
        } catch {
            recordInputFailure("Invalid MCP JSON")
            return fail(status: 400, id: nil, code: McpProtocol.parseError, message: "Parse error")
        }
        guard case .object(let obj) = element else {
            return fail(
                status: 400,
                id: nil,
                code: McpProtocol.invalidRequest,
                message: "Send one JSON-RPC message per POST; batches are not supported"
            )
        }
        let id = obj["id"].flatMap { $0 == .null ? nil : $0 }
        guard let method = obj["method"]?.primitiveContent else {
            return fail(
                status: 400,
                id: id,
                code: McpProtocol.invalidRequest,
                message: "Missing method (clients must not POST responses)"
            )
        }
        let params = obj["params"]?.objectValue ?? [:]
        let metaVersion = params["_meta"]?.objectValue?[McpProtocol.metaVersion]?.primitiveContent
        let headerVersion = header("MCP-Protocol-Version")?.trimmingCharacters(in: .whitespacesAndNewlines)

        if method == "initialize" {
            let operation = RequestOperation.parse(
                method: method,
                params: params,
                recordInputFailure: recordInputFailure
            )
            return .ok(
                ParsedRequest(
                    id: id,
                    method: method,
                    operation: operation,
                    version: McpProtocol.legacyVersions[0],
                    isModern: false
                )
            )
        }

        let version = headerVersion ?? metaVersion ?? Self.defaultLegacyVersion
        guard McpProtocol.supported.contains(version) else {
            return fail(
                status: 400,
                id: id,
                code: McpProtocol.unsupportedVersion,
                message: "Unsupported protocol version",
                data: .object([
                    "supported": .array(McpProtocol.supported.map { .string($0) }),
                    "requested": .string(version),
                ])
            )
        }

        let isModern = McpProtocol.modernVersions.contains(version)
        if isModern && id != nil {
            if let headerError = validateModernHeaders(
                id: id,
                method: method,
                params: params,
                headerVersion: headerVersion,
                metaVersion: metaVersion,
                header: header
            ) {
                return headerError
            }
        }

        let operation = RequestOperation.parse(
            method: method,
            params: params,
            recordInputFailure: recordInputFailure
        )
        return .ok(
            ParsedRequest(
                id: id,
                method: method,
                operation: operation,
                version: version,
                isModern: isModern
            )
        )
    }

    public func streams(_ request: ParsedRequest) -> Bool {
        switch request.operation {
        case .callTool, .missingToolName:
            !request.isNotification
        default:
            false
        }
    }

    public func execute(
        _ request: ParsedRequest,
        principal: Principal,
        notify: (@Sendable ([String: JsonValue]) async -> Void)? = nil
    ) async throws -> McpReply {
        if request.isNotification {
            return McpReply(status: 202, body: nil)
        }
        do {
            switch request.operation {
            case .initialize(let version):
                return ok(request, initializeResult(version: version))
            case .discover:
                return ok(request, discoverResult())
            case .ping:
                return request.isModern ? notFound(request) : ok(request, [:])
            case .listTools:
                let tools = host.tools(principal: principal)
                    .sorted { $0.name < $1.name }
                    .map { JsonValue.object($0.toJson()) }
                return ok(request, cacheableResult(key: "tools", items: tools, isModern: request.isModern))
            case .callTool(let operation):
                let result = try await callTool(operation, principal: principal, notify: notify)
                return ok(request, result.toJson())
            case .missingToolName:
                throw ToolInputError("Missing tool name")
            case .listResources:
                return ok(request, cacheableResult(key: "resources", items: [], isModern: request.isModern))
            case .listPrompts:
                return ok(request, cacheableResult(key: "prompts", items: [], isModern: request.isModern))
            case .unknown:
                return notFound(request)
            }
        } catch let error as ToolInputError {
            recordInputFailure("Invalid MCP tool input")
            return Self.errorReply(
                status: 200,
                id: request.id,
                code: McpProtocol.invalidParams,
                message: error.message
            )
        }
    }

    public static func errorReply(
        status: Int,
        id: JsonValue?,
        code: Int,
        message: String,
        data: JsonValue? = nil
    ) -> McpReply {
        var errorObject: [String: JsonValue] = [
            "code": .int(Int64(code)),
            "message": .string(message),
        ]
        if let data {
            errorObject["data"] = data
        }
        var body: [String: JsonValue] = [
            "jsonrpc": .string("2.0"),
            "error": .object(errorObject),
        ]
        if let id {
            body["id"] = id
        }
        return McpReply(status: status, body: body)
    }

    private func initializeResult(version: String) -> [String: JsonValue] {
        [
            "protocolVersion": .string(version),
            "capabilities": .object(capabilities()),
            "serverInfo": .object(serverInfo),
            "instructions": .string(instructions),
        ]
    }

    private func discoverResult() -> [String: JsonValue] {
        [
            "supportedVersions": .array(McpProtocol.supported.map { .string($0) }),
            "capabilities": .object(capabilities()),
            "instructions": .string(instructions),
            "ttlMs": .int(Self.cacheTtlMs),
            "cacheScope": .string("private"),
        ]
    }

    private func cacheableResult(key: String, items: [JsonValue], isModern: Bool) -> [String: JsonValue] {
        var result: [String: JsonValue] = [key: .array(items)]
        if isModern {
            result["ttlMs"] = .int(Self.cacheTtlMs)
            result["cacheScope"] = .string("private")
        }
        return result
    }

    private func capabilities() -> [String: JsonValue] {
        ["tools": .object(["listChanged": .bool(false)])]
    }

    private func callTool(
        _ operation: CallToolOperation,
        principal: Principal,
        notify: (@Sendable ([String: JsonValue]) async -> Void)?
    ) async throws -> ToolResult {
        let name = operation.name
        guard host.tools(principal: principal).contains(where: { $0.name == name }) else {
            throw ToolInputError("Unknown tool: \(name)")
        }
        let token = operation.progressToken
        let counter = ProgressCounter()
        let progress: @Sendable (String) async -> Void = { message in
            guard let notify, let token else { return }
            let step = counter.next()
            await notify([
                "jsonrpc": .string("2.0"),
                "method": .string("notifications/progress"),
                "params": .object([
                    "progressToken": token,
                    "progress": .int(step),
                    "message": .string(message),
                ]),
            ])
        }
        let clientName = try operation.clientName.get()
        return try await host.call(
            name: name,
            arguments: operation.arguments,
            context: ToolContext(principal: principal, clientName: clientName, progress: progress)
        )
    }

    private func ok(_ request: ParsedRequest, _ result: [String: JsonValue]) -> McpReply {
        var full = result
        if request.isModern {
            full["resultType"] = .string("complete")
            full["_meta"] = .object([McpProtocol.metaServerInfo: .object(serverInfo)])
        }
        return McpReply(
            status: 200,
            body: ["jsonrpc": .string("2.0"), "id": request.id ?? .null, "result": .object(full)]
        )
    }

    private func notFound(_ request: ParsedRequest) -> McpReply {
        Self.errorReply(
            status: request.isModern ? 404 : 200,
            id: request.id,
            code: McpProtocol.methodNotFound,
            message: "Method not found: \(request.method)"
        )
    }

    func mismatch(id: JsonValue?, message: String) -> Parsed {
        fail(status: 400, id: id, code: McpProtocol.headerMismatch, message: "Header mismatch: \(message)")
    }

    private func fail(status: Int, id: JsonValue?, code: Int, message: String, data: JsonValue? = nil) -> Parsed {
        .fail(Self.errorReply(status: status, id: id, code: code, message: message, data: data))
    }
}

private final class ProgressCounter: @unchecked Sendable {
    private let lock = NSLock()
    private var step: Int64 = 0

    func next() -> Int64 {
        lock.withLock {
            step += 1
            return step
        }
    }
}
