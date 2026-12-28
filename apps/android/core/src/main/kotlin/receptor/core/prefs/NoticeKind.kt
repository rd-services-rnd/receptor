package receptor.core.prefs

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

@Serializable(with = NoticeKind.StoredSerializer::class)
sealed interface NoticeKind {
    val stored: String

    enum class Known(override val stored: String) : NoticeKind {
        TRIED("tried"),
        MISSED("missed"),
        MODULE_UPDATED("module_updated"),
        MODULE_OFF_AFTER_UPDATE("module_off_after_update"),
        MODULE_OFF_WITH_OTHER("module_off_with_other"),
        USAGE_LIMIT("usage_limit"),
    }

    data class Unknown(override val stored: String) : NoticeKind

    object StoredSerializer : KSerializer<NoticeKind> {
        override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("receptor.core.prefs.NoticeKind", PrimitiveKind.STRING)

        override fun serialize(encoder: Encoder, value: NoticeKind) = encoder.encodeString(value.stored)

        override fun deserialize(decoder: Decoder): NoticeKind = parse(decoder.decodeString())
    }

    companion object {
        fun parse(stored: String): NoticeKind = Known.entries.firstOrNull { it.stored == stored } ?: Unknown(stored)
    }
}
