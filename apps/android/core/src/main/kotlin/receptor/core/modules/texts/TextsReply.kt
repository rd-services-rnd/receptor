package receptor.core.modules.texts

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import receptor.core.modules.ModuleMessageJson
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.hasAtMostCodePoints

sealed interface TextsReply {
    @Serializable
    data object Empty : TextsReply

    @Serializable
    class Rows(val rows: List<Map<String, String?>>) : TextsReply {
        init {
            require(rows.size <= TextsLimits.QUERY_MAX_ROWS)
            require(rows.all { row -> row.values.all { it == null || it.hasAtMostCodePoints(TextsLimits.QUERY_CELL_MAX_CODE_POINTS) } })
        }

        companion object {
            private val rowSerializer = MapSerializer(String.serializer(), String.serializer().nullable)

            fun countRowBytes(row: Map<String, String?>): Int =
                ModuleMessageJson.encode(rowSerializer, row, Int.MAX_VALUE).toByteArray().size

            val emptyReplyBytes: Int = ModuleMessageJson.encode(serializer(), Rows(emptyList()), ModuleProtocol.REPLY_MAX_BYTES).length
        }
    }
}
