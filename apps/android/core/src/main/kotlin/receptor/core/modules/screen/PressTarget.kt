package receptor.core.modules.screen
import receptor.core.modules.ModuleMessageJson

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.jsonObject

@Serializable(with = PressTarget.Serializer::class)
sealed interface PressTarget {
    object Serializer : KSerializer<PressTarget> {
        override val descriptor = buildClassSerialDescriptor("PressTarget")

        override fun serialize(encoder: Encoder, value: PressTarget) {
            require(encoder is JsonEncoder)
            val json = when (value) {
                is Point -> encoder.json.encodeToJsonElement(Point.serializer(), value)
                is NodeRef -> encoder.json.encodeToJsonElement(NodeRef.serializer(), value)
            }
            encoder.encodeJsonElement(json)
        }

        override fun deserialize(decoder: Decoder): PressTarget {
            require(decoder is JsonDecoder)
            val objectValue = decoder.decodeJsonElement().jsonObject
            val isPoint = "x" in objectValue || "y" in objectValue
            val isNode = "snapshotId" in objectValue || "id" in objectValue
            require(isPoint != isNode)
            return if (isPoint) ModuleMessageJson.decode(Point.serializer(), objectValue) else ModuleMessageJson.decode(NodeRef.serializer(), objectValue)
        }
    }
}

@Serializable
data class Point(val x: Int, val y: Int) : PressTarget

@Serializable
data class NodeRef(val snapshotId: String, val id: Int) : PressTarget {
    init {
        requireSnapshotId(snapshotId)
        require(id > 0)
    }
}

internal fun requireSnapshotId(snapshotId: String) {
    require(snapshotId.isNotEmpty() && Charsets.UTF_8.newEncoder().canEncode(snapshotId))
}
