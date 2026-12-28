package receptor.core.cli

import kotlin.test.Test
import receptor.core.cli.screen.ScreenInput
import receptor.core.cli.screen.Selector
import receptor.core.expected.CaseTable
import receptor.core.expected.ExpectedText

class CommandInputTest {
    private val options = Selector.OPTIONS + listOf("at", "wait", "into", "id", "ms", "until", "max", "timeout", "ttl", "max-mb", "to").map { Opt(it, "VALUE", "") }
    private val values = listOf<String?>(null, "", "bad", "0", "-1", "1.5s", "7d", "8d", "9223372036854775807s")

    @Test fun parsingKeepsTheCharacterisedValuesAndFailures() {
        val expected = StringBuilder()
        for (kind in listOf("tap", "type", "swipe", "scroll", "key", "wait-for", "find", "share", "receive", "revoke")) {
            val names = listNames(kind)
            val tables = LinkedHashMap<String, CaseTable>()
            for (positionals in listOf(emptyList(), listOf("n1"), listOf("1,2", "3,4"), listOf("down"), listOf("n1", "sideways"), listOf("back"), listOf("all"), listOf("abcdef"))) {
                for (first in values) for (second in values) {
                    val argv = positionals + listOfNotNull(first?.let { "--${names.first}=$it" }, second?.let { "--${names.second}=$it" })
                    val args = Args.parse(argv, options)
                    val actual = current(kind, args)
                    actual.forEach { (part, value) ->
                        tables.getOrPut(part) { CaseTable("arguments", "--${names.first}", "--${names.second}") }.add(value, positionals, first, second)
                    }
                }
            }
            tables.forEach { (part, table) -> expected.append("# $kind: $part\n\n${table.render()}\n") }
        }
        ExpectedText.requireMatch(this, "command-input.txt", expected.toString())
    }

    private fun listNames(kind: String): Pair<String, String> = when (kind) {
        "tap" -> "at" to "nth"
        "type" -> "into" to "wait"
        "swipe" -> "ms" to "wait"
        "scroll" -> "until" to "max"
        "wait-for" -> "text" to "timeout"
        "find" -> "text" to "nth"
        "share", "receive" -> "ttl" to "max-mb"
        else -> "role" to "nth"
    }

    private fun snapshot(block: () -> Any?): String = try {
        block().toString()
    } catch (e: Exception) {
        listOfNotNull(e.javaClass.simpleName, (e as? CommandFailure)?.code?.let { "exit $it" }, (e as? CommandFailure)?.reason, e.message).joinToString(": ")
    }

    private fun current(kind: String, args: Args): Map<String, String> = when (kind) {
        "tap" -> mapOf("target" to snapshot {
            when (val t = ScreenInput.parseTap(args) {}.target.getOrThrow()) {
                is ScreenInput.TapTarget.Point -> "point:${t.point}"
                is ScreenInput.TapTarget.Match -> "match:${t.selector}:${t.waitMs}"
                is ScreenInput.TapTarget.Element -> "element:${t.id}"
            }
        })
        "type" -> ScreenInput.parseType(args) {}.let { input ->
            mapOf("target" to snapshot { when (val t = input.target.getOrThrow()) {
                is ScreenInput.TypeTarget.Field -> "field:${t.label}:${t.waitMs}"
                is ScreenInput.TypeTarget.Element -> "element:${t.id}"
            } }, "text" to snapshot { input.text.getOrThrow() })
        }
        "swipe" -> ScreenInput.parseSwipe(args) {}.let { input -> mapOf("points" to snapshot { input.points.getOrThrow() }, "duration" to snapshot { input.durationMs.getOrThrow() }) }
        "scroll" -> ScreenInput.parseScroll(args) {}.let { input ->
            mapOf("target" to snapshot { input.target.getOrThrow().let {
                val id = when (it) {
                    is ScreenInput.ScrollTarget.Page -> null
                    is ScreenInput.ScrollTarget.Element -> it.id
                }
                "$id:${it.isForward}"
            } }, "repeats" to snapshot {
                when (val mode = input.mode) {
                    ScreenInput.ScrollMode.Once -> "once"
                    is ScreenInput.ScrollMode.Until -> "${mode.text}:${mode.limit.getOrThrow().requested}:${mode.limit.getOrThrow().count}"
                }
            })
        }
        "key" -> mapOf("key" to snapshot { ScreenInput.parseKey(args) {}.key.getOrThrow() })
        "wait-for" -> mapOf("query" to snapshot { ScreenInput.parseWaitFor(args) {}.query.getOrThrow().let { "${it.selector}:${it.timeoutMs}" } })
        "find" -> mapOf("selector" to snapshot { ScreenInput.parseFind(args) {}.selector.getOrThrow() })
        "share" -> FileLinkInput.parseShare(args, ArgumentContext("", "")) {}.let { mapOf("path" to snapshot { it.path.getOrThrow().value }, "lifetime" to snapshot { it.ttlMs.getOrThrow() }) }
        "receive" -> FileLinkInput.parseReceive(args, ArgumentContext("", "")) {}.let { mapOf("lifetime" to snapshot { it.ttlMs.getOrThrow() }, "limit" to snapshot { it.maxBytes.getOrThrow() }) }
        "revoke" -> mapOf("target" to snapshot { when (val t = FileLinkInput.parseRevoke(args) {}.target.getOrThrow()) {
            FileLinkInput.RevokeTarget.All -> "all"
            is FileLinkInput.RevokeTarget.Id -> t.prefix
        } })
        else -> error(kind)
    }

}
