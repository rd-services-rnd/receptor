package receptor.core.audit

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.cli.Args
import receptor.core.cli.Command
import receptor.core.cli.UsageException
import receptor.core.cli.screen.ScreenInput
import receptor.core.mcp.ReceptorCommandLine

object TypedCommandLine {
    sealed interface Share {
        data object WholeDetail : Share
        data class LengthOnly(val line: String) : Share
        data object ConnectionOnly : Share
    }

    private const val PROGRAM = "receptor"
    private const val SCREEN = "screen"
    private const val TYPE = "type"
    private const val PIN = "pin"
    private const val APPEND = "append"
    private const val OPTION_PREFIX = "--"
    private const val LINE = "line"
    private const val BACKSLASH = "\\"
    private val BACKSLASH_ESCAPE = Regex("""\\.""")
    private val TYPED_WORDS = setOf(TYPE, PIN)
    private val SHELL_QUOTES = Regex("""['"]""")
    private val WORD_BREAK = Regex("""[^\p{L}\p{N}]+""")
    private val TYPE_OPTIONS = Command.buildAllOptions(ScreenInput.TYPE_OPTIONS, listing = false, asks = false)
    private val PIN_LINE = listOf(PROGRAM, SCREEN, PIN).joinToString(" ")

    fun toShare(entry: AuditEntry, recordInputFailure: (String) -> Unit): Share {
        val stored = StoredAuditDetail.parse(entry.detail, recordInputFailure)
        if (stored == StoredAuditDetail.Invalid) return Share.ConnectionOnly
        if (stored.findPrimitiveContent(ExecAuditDetail.COMMAND_SHA256) != null) return Share.ConnectionOnly
        val texts = listTexts(entry.detail, stored)
        if (texts.any(ExecAuditDetail::couldHoldPrivateArguments)) return Share.ConnectionOnly
        if (!couldRunTypedCommand(texts)) return Share.WholeDetail
        if (entry.action != AuditAction.CMD.key) return Share.ConnectionOnly
        val line = findLine(entry.detail, stored) ?: return Share.ConnectionOnly
        val accepted = ReceptorCommandLine.parse(line) as? ReceptorCommandLine.Accepted ?: return Share.ConnectionOnly
        if (accepted.stdin != null) return Share.ConnectionOnly
        val argv = accepted.argv
        return when (argv.take(2)) {
            listOf(SCREEN, PIN) -> Share.LengthOnly(PIN_LINE)
            listOf(SCREEN, TYPE) -> buildTypeLine(argv.drop(2), recordInputFailure)?.let(Share::LengthOnly) ?: Share.ConnectionOnly
            else -> Share.ConnectionOnly
        }
    }

    private fun couldRunTypedCommand(texts: List<String>): Boolean {
        val unquoted = texts.joinToString("\n").replace(SHELL_QUOTES, "").lowercase()
        val readings = listOf(unquoted, unquoted.replace(BACKSLASH, ""), unquoted.replace(BACKSLASH_ESCAPE, " "))
        val words = readings.flatMap { it.split(WORD_BREAK) }.toSet()
        return SCREEN in words && words.any { it in TYPED_WORDS }
    }

    private fun listTexts(detail: String, stored: StoredAuditDetail): List<String> = when (stored) {
        StoredAuditDetail.Plain, StoredAuditDetail.Invalid -> listOf(detail)
        is StoredAuditDetail.Fields -> listTexts(stored.values)
    }

    private fun listTexts(element: JsonElement): List<String> = when (element) {
        JsonNull -> emptyList()
        is JsonPrimitive -> listOf(element.content)
        is JsonObject -> element.keys.toList() + element.values.flatMap(::listTexts)
        is JsonArray -> element.flatMap(::listTexts)
    }

    private fun findLine(detail: String, stored: StoredAuditDetail): String? = when (stored) {
        StoredAuditDetail.Plain -> detail
        StoredAuditDetail.Invalid -> null
        is StoredAuditDetail.Fields -> stored.findPrimitiveContent(LINE)
    }

    private fun buildTypeLine(args: List<String>, recordInputFailure: (String) -> Unit): String? {
        val parsed = parseTypeArgs(args, recordInputFailure) ?: return null
        val text = ScreenInput.parseType(parsed, recordInputFailure).text.getOrNull() ?: return null
        val append = (OPTION_PREFIX + APPEND).takeIf { parsed.flag(APPEND) }
        return listOfNotNull(PROGRAM, SCREEN, TYPE, "[${text.length} characters]", append).joinToString(" ")
    }

    private fun parseTypeArgs(args: List<String>, recordInputFailure: (String) -> Unit): Args? = try {
        Args.parse(args, TYPE_OPTIONS)
    } catch (e: UsageException) {
        recordInputFailure("Typed command arguments unreadable")
        null
    }
}
