package receptor.core.modules.texts

import kotlinx.serialization.KSerializer
import receptor.core.modules.ModuleAbility.Tier
import receptor.core.modules.ModuleCall
import receptor.core.modules.ModuleEvent
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.modules.ModuleMessageJson
import receptor.core.modules.ModuleProtocol

class TextsCall<Q : TextsRequest, A : TextsReply> private constructor(
    val key: String,
    override val code: Int,
    override val tier: Tier,
    private val request: KSerializer<Q>,
    private val reply: KSerializer<A>,
    val deadlineMs: Long = ModuleProtocol.CALL_TIMEOUT_MS,
    override val callback: ModuleEvent<TextsEvent.Received>? = null,
) : ModuleCall<Q, A> {
    override val targetInterface get() = Standard.TEXTS
    override fun timeoutMs(args: Q): Long = deadlineMs

    fun parseRequest(json: String): Q = ModuleMessageJson.parse(request, json, ModuleProtocol.REQUEST_MAX_BYTES, strict = true)
    override fun encodeRequest(value: Q): String = ModuleMessageJson.encode(request, value, ModuleProtocol.REQUEST_MAX_BYTES)
    fun encodeReply(value: A): String = ModuleMessageJson.encode(reply, value, ModuleProtocol.REPLY_MAX_BYTES)

    override fun parseReply(json: String, args: Q): A =
        ModuleMessageJson.parse(reply, json, ModuleProtocol.REPLY_MAX_BYTES, strict = true).also { answer ->
            if (answer is TextsReply.Rows && args is TextsRequest.Query) {
                val columns = args.projection.toSet()
                require(answer.rows.size <= args.limit && answer.rows.all { it.keys == columns })
            }
        }

    companion object {
        private const val SEND_TIMEOUT_MS = 10_000L
        val SEND = TextsCall("send", 1, Tier.OUTBOUND, TextsRequest.Send.serializer(), TextsReply.Empty.serializer(), SEND_TIMEOUT_MS)
        val QUERY = TextsCall("query", 2, Tier.READ, TextsRequest.Query.serializer(), TextsReply.Rows.serializer())
        val WATCH = TextsCall("watch", 3, Tier.READ, TextsRequest.Empty.serializer(), TextsReply.Empty.serializer(), callback = TextsEvent.TEXT_RECEIVED)
        val entries = listOf(SEND, QUERY, WATCH)
    }
}
