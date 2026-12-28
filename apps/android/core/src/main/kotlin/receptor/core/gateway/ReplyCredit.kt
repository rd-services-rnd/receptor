package receptor.core.gateway

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

class ReplyCredit(windowBytes: Long = GatewayReply.REPLY_WINDOW_BYTES) {
    private val allowanceBytes = MutableStateFlow(windowBytes)

    fun grant(bytes: Long) = allowanceBytes.update { it + bytes }

    suspend fun take(bytes: Long) {
        allowanceBytes.first { it > 0 }
        allowanceBytes.update { it - bytes }
    }

    suspend fun takeText(text: String) = take(countUtf8Bytes(text))
}
