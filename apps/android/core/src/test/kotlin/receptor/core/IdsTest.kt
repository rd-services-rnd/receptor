package receptor.core

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import receptor.core.events.Webhooks

class IdsTest {
    @Test fun tokensShortIdsAndWebhookSecretsAreTheGivenEntropyEncoded() {
        val alphabet = "abcdefghijkmnpqrstuvwxyz23456789"
        for (seed in 0..31) {
            val entropy = { sizeBytes: Int -> ByteArray(sizeBytes) { (seed * 7 + it * 13).toByte() } }
            var indexReads = 0
            val fill: (ByteArray) -> Unit = { bytes -> entropy(bytes.size).copyInto(bytes) }
            val ids = Ids(fill) { bound ->
                assertEquals(alphabet.length, bound)
                (seed + indexReads++ * 11) % bound
            }
            for (sizeBytes in listOf(0, 1, 2, 3, 16, 18, 24, 32, 64)) assertEquals(toBase64Url(entropy(sizeBytes)), ids.token(sizeBytes))
            for (length in listOf(-1, 0, 1, 6, 8, 10, 31, 64)) {
                val firstRead = indexReads
                assertEquals((0 until length).map { alphabet[(seed + (firstRead + it) * 11) % alphabet.length] }.joinToString(""), ids.short(length))
            }
            assertEquals("whsec_" + Base64.getEncoder().encodeToString(entropy(32)), Webhooks.newSecret(fill))
            assertEquals("msg_" + toBase64Url(entropy(16)), Webhooks.newId(ids))
        }
        assertEquals("AA0aJzRBTltodYKPnKm2ww", Ids({ bytes -> bytes.indices.forEach { bytes[it] = (it * 13).toByte() } }) { 0 }.token(16))
    }

    private fun toBase64Url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}
