package receptor.core.remote

import receptor.core.findText
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Base64

class SignedNarrowing(val seq: Long, val narrowing: RemoteNarrowing, val signature: ByteArray) {
    fun toWire(): JsonObject = buildJsonObject {
        put(SEQ, seq)
        put(KIND, narrowing.kind.wireName)
        put(REF, narrowing.toRefText())
        put(SIGNATURE, Base64.getUrlEncoder().withoutPadding().encodeToString(signature))
    }

    companion object {
        const val SEQ = "seq"
        const val KIND = "kind"
        const val REF = "ref"
        const val SIGNATURE = "signature"
        const val MAX_SEQ = 9_007_199_254_740_991L
        private val SEQ_SHAPE = Regex("^[1-9][0-9]{0,15}$")
        private val FIELDS = setOf(SEQ, KIND, REF, SIGNATURE)

        fun parse(fields: JsonObject): SignedNarrowing {
            require(fields.keys == FIELDS) { "Signed narrowing fields are not the expected set" }
            val seq = parseSeq(fields[SEQ] as? JsonPrimitive)
            val narrowing = RemoteNarrowing.parse(fields.findText(KIND), fields.findText(REF))
            val signature = requireNotNull(P256.findRawSignature(fields.findText(SIGNATURE))) { "Unreadable narrowing signature" }
            return SignedNarrowing(seq, narrowing, signature)
        }

        fun findSeq(text: String): Long? = text.takeIf(SEQ_SHAPE::matches)?.toLongOrNull()?.takeIf { it <= MAX_SEQ }

        private fun parseSeq(value: JsonPrimitive?): Long {
            val text = value?.takeUnless { it.isString }?.content
            return requireNotNull(text?.let(::findSeq)) { "Unreadable narrowing seq" }
        }
    }
}
