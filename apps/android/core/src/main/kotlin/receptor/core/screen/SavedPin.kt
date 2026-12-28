package receptor.core.screen

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

class SavedPin private constructor(private val digits: String) {
    fun revealDigitsToSealOrType(): String = digits

    override fun toString(): String = MASK

    object Serializer : KSerializer<SavedPin> {
        override val descriptor = PrimitiveSerialDescriptor("SavedPin", PrimitiveKind.STRING)

        override fun deserialize(decoder: Decoder): SavedPin = requireNotNull(find(decoder.decodeString()))

        override fun serialize(encoder: Encoder, value: SavedPin) {
            encoder.encodeString(value.digits)
        }
    }

    companion object {
        private const val MASK = "[PIN]"

        fun find(text: CharSequence): SavedPin? = text.toString().takeIf(PinInput::isValid)?.let(::SavedPin)
    }
}
