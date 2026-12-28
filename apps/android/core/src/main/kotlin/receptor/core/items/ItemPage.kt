package receptor.core.items

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.cli.Call
import receptor.core.policy.Redact

internal class ItemPage<T> private constructor(val items: List<T>, private val hasMore: Boolean) {
    suspend fun emit(call: Call, empty: String = Call.EMPTY_LIST, toRecord: (T) -> JsonObject) {
        emitIndexed(call, empty) { _, item -> toRecord(item) }
    }

    suspend fun emitIndexed(call: Call, empty: String, toRecord: (Int, T) -> JsonObject) {
        call.emitList(items.mapIndexed(toRecord), empty)
        if (hasMore) call.err("Note: there are more. Use --limit for more than ${items.size}.")
    }

    companion object {
        const val DEFAULT_LIMIT = 50
        const val MAX_LIMIT = 10_000

        suspend fun <T> read(call: Call, list: suspend (Int) -> List<T>): ItemPage<T> {
            val limit = (call.limit ?: DEFAULT_LIMIT).coerceIn(1, MAX_LIMIT)
            val found = list(limit + 1)
            return ItemPage(found.take(limit), found.size > limit)
        }
    }
}

internal fun buildItem(vararg fields: Pair<String, JsonElement?>): JsonObject =
    JsonObject(fields.mapNotNull { (key, value) -> value?.let { key to it } }.toMap())

internal fun toText(text: String?): JsonPrimitive? = text?.takeIf { it.isNotEmpty() }?.let(::JsonPrimitive)

internal fun toTextWithoutCodes(text: String?): JsonPrimitive? = toText(Redact.codes(text))

internal fun toTexts(texts: List<String>): JsonArray = JsonArray(texts.map(::JsonPrimitive))
