package app.receptor.module.sms

import receptor.core.modules.ModuleProtocol
import receptor.core.modules.texts.TextsLimits
import receptor.core.modules.texts.TextsReply
import receptor.core.modules.texts.TextsRequest

internal object QueryRows {
    fun read(request: TextsRequest.Query, next: () -> Map<String, String?>?): TextsReply.Rows {
        var bytes = TextsReply.Rows.emptyReplyBytes
        val rows = buildList {
            repeat(request.limit) {
                val row = next()?.mapValues { (_, cell) -> cell?.takeCodePoints() } ?: return@buildList
                val rowBytes = TextsReply.Rows.countRowBytes(row) + if (isEmpty()) 0 else 1
                if (bytes + rowBytes > ModuleProtocol.REPLY_MAX_BYTES) return@buildList
                bytes += rowBytes
                add(row)
            }
        }
        return TextsReply.Rows(rows)
    }

    private fun String.takeCodePoints(): String {
        val count = codePointCount(0, length)
        return if (count <= TextsLimits.QUERY_CELL_MAX_CODE_POINTS) this
        else substring(0, offsetByCodePoints(0, TextsLimits.QUERY_CELL_MAX_CODE_POINTS))
    }
}
