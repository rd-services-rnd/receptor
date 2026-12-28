package receptor.core.modules

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.modules.ModuleDeclarationFailure.Field
import receptor.core.modules.ModuleDeclarationFailure.Reason
import receptor.core.skills.Guide
import java.util.Collections

class DeclaredGuide private constructor(val topic: String, val target: ModuleInterface, val digest: String, val size: Int) {
    fun matches(file: Guide) = file.topic == topic && file.digest == digest && file.size == size

    internal fun toJson(includeContent: Boolean) = buildJsonObject {
        put(Field.TOPIC.key, topic)
        put(Field.INTERFACE.key, target.key)
        if (includeContent) {
            put(Field.DIGEST.key, digest)
            put(Field.SIZE.key, size)
        }
    }

    companion object {
        const val MAX_GUIDES = 4
        private val digestPattern = Regex("sha256:[a-f0-9]{64}")

        internal fun parse(document: JsonObject, interfaces: Set<ModuleInterface>, sandbox: Boolean): List<DeclaredGuide> {
            if (Field.GUIDES.key !in document) return emptyList()
            if (sandbox) fail(Field.GUIDES, Reason.INVALID)
            return combine(document.readArray(Field.GUIDES, MAX_GUIDES).map { item ->
                val entry = item as? JsonObject ?: fail(Field.GUIDES, Reason.INVALID)
                if (entry.size != 4) fail(Field.GUIDES, Reason.INVALID)
                val topic = entry.readString(Field.TOPIC, 32, Guide.topicPattern)
                val target = interfaces.singleOrNull { entry[Field.INTERFACE.key] == JsonPrimitive(it.key) }
                    ?: fail(Field.INTERFACE, Reason.INVALID)
                if (ModuleInterface.findStandard(target) == null) fail(Field.INTERFACE, Reason.UNSUPPORTED)
                val digest = entry.readString(Field.DIGEST, 71, digestPattern)
                val size = entry[Field.SIZE.key]?.toString()?.toIntOrNull()
                if (size == null || size !in 1..Guide.MAX_BYTES) fail(Field.SIZE, Reason.LIMIT)
                DeclaredGuide(topic, target, digest, size)
            })
        }

        internal fun combine(items: List<DeclaredGuide>): List<DeclaredGuide> {
            if (items.size > MAX_GUIDES) fail(Field.GUIDES, Reason.LIMIT)
            if (items.distinctBy { it.target }.size != items.size || items.distinctBy { it.topic }.size != items.size) {
                fail(Field.GUIDES, Reason.DUPLICATE)
            }
            return Collections.unmodifiableList(items.sortedBy { it.topic })
        }
    }
}
