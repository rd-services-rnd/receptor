package receptor.core.modules

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import receptor.core.ReceptorJson
import receptor.core.modules.ModuleDeclarationFailure.Field
import receptor.core.modules.ModuleDeclarationFailure.Reason

internal object ModuleJson {
    private const val END_OF_VALUE = """(?=[ \t\r\n,}\]]|$)"""
    private val token = listOf(
        """[ \t\r\n]++""",
        """"(?:[^"\\\x00-\x1f]++|\\(?:["\\/bfnrt]|u[0-9a-fA-F]{4}))*+"""",
        "(?:true|false|null)$END_OF_VALUE",
        """-?(?:0|[1-9][0-9]*+)(?:\.[0-9]++)?(?:[eE][+-]?[0-9]++)?$END_OF_VALUE""",
        """[\[\]{}:,]""",
    ).joinToString("|").toPattern()

    fun parse(json: String): JsonObject = parse(json, ModuleDeclarationLimits.MAX_BYTES) { fail(it) }

    fun parseMessage(json: String, maxBytes: Int): JsonObject =
        parse(json, maxBytes) { throw SerializationException("Invalid module message") }

    fun checkBytes(json: String, maxBytes: Int) {
        require(json.length <= maxBytes && json.toByteArray().size <= maxBytes)
        require(Charsets.UTF_8.newEncoder().canEncode(json))
    }

    private fun parse(json: String, maxBytes: Int, fail: (Reason) -> Nothing): JsonObject {
        if (json.length > maxBytes || json.toByteArray().size > maxBytes) {
            fail(Reason.LIMIT)
        }
        if (!Charsets.UTF_8.newEncoder().canEncode(json)) fail(Reason.INVALID)
        validateTokens(json, fail)
        return try {
            ReceptorJson.parseToJsonElement(json) as? JsonObject ?: fail(Reason.INVALID)
        } catch (_: SerializationException) {
            fail(Reason.INVALID)
        }
    }

    private fun validateTokens(json: String, fail: (Reason) -> Nothing) {
        val containers = mutableListOf<MutableSet<String>?>()
        val matcher = token.matcher(json)
        var offset = 0
        var previousString: String? = null
        while (offset < json.length) {
            if (!matcher.region(offset, json.length).lookingAt()) fail(Reason.INVALID)
            val part = matcher.group()
            offset = matcher.end()
            if (part.isBlank()) continue
            when (part) {
                "{", "[" -> {
                    if (containers.size == ModuleDeclarationLimits.MAX_DEPTH) fail(Reason.LIMIT)
                    containers.add(if (part == "{") mutableSetOf() else null)
                }
                "}", "]" -> {
                    if (containers.isEmpty()) fail(Reason.INVALID)
                    containers.removeAt(containers.lastIndex)
                }
                ":" -> {
                    val keys = containers.lastOrNull() ?: fail(Reason.INVALID)
                    val rawKey = previousString ?: fail(Reason.INVALID)
                    if (!keys.add(ReceptorJson.decodeFromString<String>(rawKey))) fail(Reason.DUPLICATE)
                }
            }
            previousString = part.takeIf { it.startsWith('"') }
        }
        if (containers.isNotEmpty()) fail(Reason.INVALID)
    }

    private fun fail(reason: Reason): Nothing = throw ModuleDeclarationFailure(Field.DOCUMENT, reason)
}
