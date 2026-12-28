package receptor.core.audit

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.sha256Hex

object ExecDetailShortener {
    private const val LONGEST_GAP_NOTE = 60

    fun toFit(detail: JsonObject, command: String, maxLength: Int): JsonObject {
        if (detail.toString().length <= maxLength) return detail
        val hash = ExecAuditDetail.COMMAND_SHA256 to JsonPrimitive(sha256Hex(command))
        fun withCommand(text: String) = JsonObject(detail + (ExecAuditDetail.COMMAND to JsonPrimitive(text)) + hash)
        val room = (maxLength - withCommand("").toString().length - LONGEST_GAP_NOTE).coerceAtLeast(0) / 2
        val head = command.take(countThatFit(command, room)).dropLastWhile(Char::isHighSurrogate)
        val tail = command.takeLast(countThatFit(command.reversed(), room)).dropWhile(Char::isLowSurrogate)
        val leftOut = command.length - head.length - tail.length
        return withCommand("$head … [$leftOut characters left out] … $tail")
    }

    private fun countThatFit(text: String, room: Int): Int {
        var used = 0
        return text.takeWhile { character ->
            used += toStoredLength(character)
            used <= room
        }.length
    }

    private fun toStoredLength(character: Char): Int = JsonPrimitive(character.toString()).toString().length - 2
}
