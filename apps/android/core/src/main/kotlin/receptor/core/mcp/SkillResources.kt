package receptor.core.mcp

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.skills.Guide

class SkillResources(private val current: (Principal) -> List<Guide>) {
    fun answer(operation: RequestOperation, principal: Principal): JsonObject? {
        val files = current(principal)
        val file = if (operation is RequestOperation.Lookup) {
            val found = files.singleOrNull { it.uri == operation.uri } ?: return null
            current(principal).singleOrNull { it.uri == found.uri && it.digest == found.digest } ?: return null
        } else null
        return buildJsonObject {
            put("ttlMs", 0)
            put("cacheScope", "private")
            when (operation) {
                RequestOperation.ListSkills -> put("skills", JsonArray(files.map { it.entry() }))
                RequestOperation.ListResources -> put("resources", JsonArray(files.map { it.resource() }))
                is RequestOperation.Lookup -> {
                    val checked = requireNotNull(file)
                    if (operation.read) put("contents", JsonArray(listOf(checked.content())))
                    else put("skill", checked.entry())
                }
                else -> error("Expected a guide request")
            }
        }
    }

    private fun Guide.entry() = buildJsonObject {
        put("uri", uri)
        put("frontmatter", buildJsonObject {
            put("name", name)
            put("description", description)
        })
        put("resources", JsonArray(listOf(buildJsonObject {
            put("uri", uri)
            put("digest", digest)
            put("size", size)
        })))
    }

    private fun Guide.resource() = buildJsonObject {
        put("uri", uri)
        put("name", name)
        put("description", description)
        put("mimeType", MIME_TYPE)
        put("size", size)
    }

    private fun Guide.content() = buildJsonObject {
        put("uri", uri)
        put("mimeType", MIME_TYPE)
        put("text", text)
    }

    companion object {
        const val EXTENSION = "io.modelcontextprotocol/skills"
        const val MIME_TYPE = "text/markdown"
    }
}
