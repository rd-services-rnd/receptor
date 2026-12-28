@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package receptor.core.modules

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal object ModuleMessageJson {
    private val json = Json { ignoreUnknownKeys = true }
    private val strictJson = Json { ignoreUnknownKeys = false }

    fun <T> parse(serializer: KSerializer<T>, value: String, maxBytes: Int, strict: Boolean = false): T =
        decode(serializer, ModuleJson.parseMessage(value, maxBytes), strict)

    fun <T> encode(serializer: KSerializer<T>, value: T, maxBytes: Int): String =
        json.encodeToString(serializer, value).also { ModuleJson.checkBytes(it, maxBytes) }

    fun <T> decode(serializer: KSerializer<T>, element: JsonElement, strict: Boolean = false): T {
        requireType(serializer.descriptor, element)
        return (if (strict) strictJson else json).decodeFromJsonElement(serializer, element)
    }

    private fun requireType(type: SerialDescriptor, value: JsonElement) {
        if (value == JsonNull) {
            require(type.isNullable)
            return
        }
        when (type.kind) {
            StructureKind.CLASS, StructureKind.OBJECT -> {
                require(value is JsonObject)
                for (index in 0 until type.elementsCount) {
                    val element = value[type.getElementName(index)] ?: continue
                    requireType(type.getElementDescriptor(index), element)
                }
            }
            StructureKind.LIST -> {
                require(value is JsonArray)
                value.forEach { requireType(type.getElementDescriptor(0), it) }
            }
            StructureKind.MAP -> {
                require(value is JsonObject)
                require(type.getElementDescriptor(0).kind == PrimitiveKind.STRING)
                value.values.forEach { requireType(type.getElementDescriptor(1), it) }
            }
            PrimitiveKind.STRING, SerialKind.ENUM -> require(value is JsonPrimitive && value.isString)
            PrimitiveKind.DOUBLE -> require(value is JsonPrimitive && !value.isString && value.content.toDoubleOrNull()?.isFinite() == true)
            PrimitiveKind.FLOAT -> require(value is JsonPrimitive && !value.isString && value.content.toFloatOrNull()?.isFinite() == true)
            PrimitiveKind.INT -> require(value is JsonPrimitive && !value.isString && value.content.toIntOrNull() != null)
            PrimitiveKind.LONG -> require(value is JsonPrimitive && !value.isString && value.content.toLongOrNull() != null)
            PrimitiveKind.BOOLEAN -> require(value is JsonPrimitive && !value.isString && value.content in setOf("true", "false"))
            else -> error("Unsupported module JSON type")
        }
    }
}
