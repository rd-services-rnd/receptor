package receptor.core.mcp

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import receptor.core.ReceptorJson
import receptor.core.wire.ExecMode
import java.util.Base64

class McpServer(
    private val host: ToolHost,
    private val serverName: String,
    private val serverVersion: String,
    private val instructions: (ExecMode) -> String,
    private val recordInputFailure: (String) -> Unit,
    private val skills: SkillResources? = null,
) {
    private val serverInfo = buildJsonObject {
        put("name", serverName)
        put("version", serverVersion)
    }

    fun parse(body: String, header: (String) -> String?): Parsed {
        val element = try {
            ReceptorJson.parseToJsonElement(body)
        } catch (e: Exception) {
            recordInputFailure("Invalid MCP JSON")
            return fail(400, null, Protocol.PARSE_ERROR, "Parse error")
        }
        val obj = element as? JsonObject
            ?: return fail(400, null, Protocol.INVALID_REQUEST, "Send one JSON-RPC message per POST; batches are not supported")
        val id = obj["id"]?.takeUnless { it is JsonNull }
        val method = (obj["method"] as? JsonPrimitive)?.contentOrNull
            ?: return fail(400, id, Protocol.INVALID_REQUEST, "Missing method (clients must not POST responses)")
        val params = obj["params"] as? JsonObject ?: JsonObject(emptyMap())
        val meta = params["_meta"] as? JsonObject
        val metaVersion = (meta?.get(Protocol.META_VERSION) as? JsonPrimitive)?.contentOrNull
        val headerVersion = header("MCP-Protocol-Version")?.trim()

        if (method == "initialize") {
            return Parsed.Ok(ParsedRequest(id, method, parseRequestOperation(method, params, recordInputFailure), Protocol.INITIALIZE_VERSIONS.first(), modern = false))
        }

        val version = headerVersion ?: metaVersion ?: "2025-03-26"
        if (version !in Protocol.SUPPORTED) {
            return fail(400, id, Protocol.UNSUPPORTED_VERSION, "Unsupported protocol version", buildJsonObject {
                put("supported", JsonArray(Protocol.SUPPORTED.map(::JsonPrimitive)))
                put("requested", version)
            })
        }
        val modern = version in Protocol.MODERN_VERSIONS
        if (modern && id != null) {
            if (headerVersion == null) return mismatch(id, "Missing MCP-Protocol-Version header")
            if (metaVersion == null) return mismatch(id, "Missing _meta.${Protocol.META_VERSION}")
            if (metaVersion != headerVersion) {
                return mismatch(id, "MCP-Protocol-Version header '$headerVersion' does not match body '$metaVersion'")
            }
            val headerMethod = header("Mcp-Method")
                ?: return mismatch(id, "Missing Mcp-Method header")
            if (headerMethod != method) {
                return mismatch(id, "Mcp-Method header '$headerMethod' does not match body '$method'")
            }
            if (method in NAMED_METHODS) {
                val field = if (method == "resources/read") "uri" else "name"
                val bodyName = (params[field] as? JsonPrimitive)?.contentOrNull
                val raw = header("Mcp-Name") ?: return mismatch(id, "Missing Mcp-Name header")
                val headerName = decodeHeaderValue(raw, recordInputFailure)
                    ?: return mismatch(id, "Mcp-Name header is not valid")
                if (headerName != bodyName) {
                    return mismatch(id, "Mcp-Name header '$headerName' does not match body '$bodyName'")
                }
            }
        }
        return Parsed.Ok(ParsedRequest(id, method, parseRequestOperation(method, params, recordInputFailure), version, modern))
    }

    fun streams(request: ParsedRequest) =
        (request.operation is RequestOperation.CallTool || request.operation is RequestOperation.MissingToolName) && !request.isNotification

    suspend fun execute(
        request: ParsedRequest,
        principal: Principal,
        notify: (suspend (JsonObject) -> Unit)?,
    ): McpReply {
        if (request.isNotification) return McpReply(202, null)
        return try {
            when (val operation = request.operation) {
                is RequestOperation.Initialize -> ok(request, initialize(operation, principal.execMode))
                RequestOperation.Discover -> ok(request, discover(principal.execMode, request.modern))
                RequestOperation.Ping -> if (request.modern) notFound(request) else ok(request, JsonObject(emptyMap()))
                RequestOperation.ListTools -> ok(request, buildJsonObject {
                    put("tools", JsonArray(host.tools(principal).sortedBy { it.name }.map { it.toJson() }))
                    if (request.modern) {
                        put("ttlMs", 0)
                        put("cacheScope", "private")
                    }
                })
                is RequestOperation.CallTool -> ok(request, callTool(operation, principal, notify).toJson())
                RequestOperation.MissingToolName -> throw ToolInputException("Missing tool name")
                RequestOperation.ListSkills, is RequestOperation.Lookup, RequestOperation.ListResources -> {
                    if (request.modern && skills != null) {
                        val result = skills.answer(operation, principal)
                            ?: return error(request, 200, Protocol.INVALID_PARAMS, "Unknown resource")
                        ok(request, result)
                    } else if (operation == RequestOperation.ListResources) emptyResources(request)
                    else notFound(request)
                }
                RequestOperation.ListPrompts -> ok(request, buildJsonObject {
                    put("prompts", JsonArray(emptyList()))
                    if (request.modern) { put("ttlMs", 3_600_000); put("cacheScope", "private") }
                })
                RequestOperation.Unknown -> notFound(request)
            }
        } catch (e: ToolInputException) {
            recordInputFailure("Invalid MCP tool input")
            error(request, 200, Protocol.INVALID_PARAMS, e.message ?: "Invalid params")
        }
    }

    private fun emptyResources(request: ParsedRequest) = ok(request, buildJsonObject {
        put("resources", JsonArray(emptyList()))
        if (request.modern) {
            put("ttlMs", 3_600_000)
            put("cacheScope", "private")
        }
    })

    private fun initialize(operation: RequestOperation.Initialize, mode: ExecMode): JsonObject {
        return buildJsonObject {
            put("protocolVersion", operation.version)
            put("capabilities", capabilities())
            put("serverInfo", serverInfo)
            put("instructions", instructions(mode))
        }
    }

    private fun discover(mode: ExecMode, modern: Boolean) = buildJsonObject {
        put("supportedVersions", JsonArray(Protocol.SUPPORTED.map(::JsonPrimitive)))
        put("capabilities", capabilities(modern))
        put("instructions", instructions(mode))
        put("ttlMs", 0)
        put("cacheScope", "private")
    }

    private fun capabilities(modern: Boolean = false) = buildJsonObject {
        if (modern && skills != null) {
            put("resources", buildJsonObject {})
            put("extensions", buildJsonObject { put(SkillResources.EXTENSION, buildJsonObject {}) })
        }
        put("tools", buildJsonObject { put("listChanged", false) })
    }

    private suspend fun callTool(
        operation: RequestOperation.CallTool,
        principal: Principal,
        notify: (suspend (JsonObject) -> Unit)?,
    ): ToolResult {
        val name = operation.name
        if (host.tools(principal).none { it.name == name }) throw ToolInputException("Unknown tool: $name")
        val token = operation.progressToken
        var step = 0
        val progress: suspend (String) -> Unit = { message ->
            if (notify != null && token != null) {
                step++
                notify(buildJsonObject {
                    put("jsonrpc", "2.0")
                    put("method", "notifications/progress")
                    put("params", buildJsonObject {
                        put("progressToken", token)
                        put("progress", step)
                        put("message", message)
                    })
                })
            }
        }
        return host.call(name, operation.arguments, ToolContext(principal, operation.clientName, progress))
    }

    private fun ok(request: ParsedRequest, result: JsonObject): McpReply {
        val full = if (request.modern) {
            JsonObject(result + mapOf(
                "resultType" to JsonPrimitive("complete"),
                "_meta" to buildJsonObject { put(Protocol.META_SERVER_INFO, serverInfo) },
            ))
        } else result
        return McpReply(200, buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", request.id ?: JsonNull)
            put("result", full)
        })
    }

    private fun notFound(request: ParsedRequest) =
        error(request, if (request.modern) 404 else 200, Protocol.METHOD_NOT_FOUND, "Method not found: ${request.method}")

    private fun error(request: ParsedRequest, status: Int, code: Int, message: String) =
        errorReply(status, request.id, code, message)

    private fun mismatch(id: JsonElement?, message: String) =
        fail(400, id, Protocol.HEADER_MISMATCH, "Header mismatch: $message")

    private fun fail(status: Int, id: JsonElement?, code: Int, message: String, data: JsonElement? = null) =
        Parsed.Fail(errorReply(status, id, code, message, data))

    companion object {
        private val NAMED_METHODS = setOf("tools/call", "resources/read", "prompts/get")

        fun errorReply(status: Int, id: JsonElement?, code: Int, message: String, data: JsonElement? = null) =
            McpReply(status, buildJsonObject {
                put("jsonrpc", "2.0")
                id?.let { put("id", it) }
                put("error", buildJsonObject {
                    put("code", code)
                    put("message", message)
                    data?.let { put("data", it) }
                })
            })

        fun decodeHeaderValue(raw: String, recordInputFailure: receptor.core.FailureRecorder): String? {
            if (raw.startsWith("=?base64?") && raw.endsWith("?=") && raw.length >= 11) {
                return try {
                    String(Base64.getDecoder().decode(raw.substring(9, raw.length - 2)), Charsets.UTF_8)
                } catch (e: IllegalArgumentException) {
                    recordInputFailure("Invalid MCP header encoding")
                    null
                }
            }
            if (raw.any { it.code < 0x20 && it != '\t' || it.code > 0x7e }) return null
            return raw
        }
    }
}
