package receptor.core.policy

import receptor.core.cli.Description

object RequestText {
    private const val MOST_LINE_BREAKS = 4
    private const val MOST_SPACES = 40
    private const val LINE_BREAK = "\n"
    private val ONE_LINE_FIELDS = setOf("To", "File", "Link", "Site")

    private const val JOINER = 0x200D
    private const val NON_JOINER = 0x200C
    private const val BLACK_FLAG = 0x1F3F4
    private const val FLAG_END = 0xE007F
    private const val MOST_FLAG_LETTERS = 6
    private val FLAG_LETTERS = 0xE0020..0xE007E
    private val EMOJI_STYLES = 0xFE00..0xFE0F
    private val LETTER_STYLES = (0x180B..0x180D).toSet() + 0x180F + (0xE0100..0xE01EF)
    private val SYMBOL_TYPES = setOf(Character.OTHER_SYMBOL, Character.MATH_SYMBOL, Character.MODIFIER_SYMBOL).map { it.toInt() }.toSet()
    private val LETTER_TYPES = setOf(Character.OTHER_LETTER, Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK).map { it.toInt() }.toSet()
    private val HIDDEN_TYPES = setOf(Character.CONTROL, Character.FORMAT, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR).map { it.toInt() }.toSet()
    private val VISIBLE_NUMBER_SIGNS = (0x0600..0x0605).toSet() + 0x06DD + 0x08E2
    private val BLANK_LETTERS = setOf(0x034F, 0x115F, 0x1160, 0x17B4, 0x17B5, 0x2065, 0x2800, 0x3164, 0xFFA0) + (0x180B..0x180F) + (0xFFF0..0xFFF8)
    private val INVISIBLE_PLANE = 0xE0000..0xE0FFF

    private val LONG_LINE_BREAKS = Regex("""\n(?:[\t\p{Zs}]*\n){$MOST_LINE_BREAKS,}""")
    private val LONG_SPACES = Regex("""[\t\p{Zs}]{${MOST_SPACES + 1},}""")

    fun toVisible(request: ConfirmRequest): ConfirmRequest = request.copy(
        action = toVisible(request.action),
        provenance = request.provenance?.let(::toVisible),
        description = request.description?.let(::toVisible),
        why = request.why?.let(::toVisible),
        steps = request.steps.map { it.copy(description = it.description?.let(::toVisible), command = toVisible(it.command)) },
        viewPath = request.viewPath?.let(::toVisibleLine),
        messagingAct = request.messagingAct?.let(::toVisible),
    )

    fun toVisible(description: Description): Description = description.copy(
        title = toVisible(description.title),
        fields = description.fields.map { (label, value) -> label to if (label in ONE_LINE_FIELDS) toVisibleLine(value) else toVisible(value) },
    )

    fun toVisible(text: String): String = markHidden(text.replace("\r\n", LINE_BREAK))
        .replace(LONG_LINE_BREAKS) { match -> LINE_BREAK + toMark('\n'.code, match.value.count { it == '\n' }) + LINE_BREAK }
        .replace(LONG_SPACES) { match -> toMark(match.value.first().code, match.value.length) }

    private fun markHidden(text: String): String = buildString {
        val points = text.codePoints().toArray()
        var i = 0
        while (i < points.size) {
            val point = points[i]
            if (!isHidden(point) || isPartOfVisibleText(points, i)) {
                appendCodePoint(point)
                i++
                continue
            }
            val start = i
            while (i < points.size && points[i] == point) i++
            append(toMark(point, i - start))
        }
    }

    private fun isHidden(point: Int): Boolean = when {
        point == '\n'.code || point == '\t'.code || point in VISIBLE_NUMBER_SIGNS -> false
        point in BLANK_LETTERS || point in EMOJI_STYLES || point in INVISIBLE_PLANE -> true
        else -> Character.getType(point) in HIDDEN_TYPES
    }

    private fun isPartOfVisibleText(points: IntArray, i: Int): Boolean {
        val before = points.getOrNull(i - 1) ?: return false
        return when (points[i]) {
            JOINER -> joinsEmoji(before, points.getOrNull(i + 1)) || joinsLetters(before, points.getOrNull(i + 1))
            NON_JOINER -> joinsLetters(before, points.getOrNull(i + 1))
            in EMOJI_STYLES -> !isHidden(before) && !Character.isWhitespace(before)
            in LETTER_STYLES -> Character.getType(before) == Character.OTHER_LETTER.toInt()
            else -> isInFlag(points, i)
        }
    }

    private fun joinsEmoji(before: Int, after: Int?): Boolean =
        after != null && (before in EMOJI_STYLES || Character.getType(before) in SYMBOL_TYPES) && Character.getType(after) in SYMBOL_TYPES

    private fun joinsLetters(before: Int, after: Int?): Boolean =
        after != null && Character.getType(before) in LETTER_TYPES && Character.getType(after) in LETTER_TYPES

    private fun isInFlag(points: IntArray, i: Int): Boolean {
        var start = i - 1
        while (start > 0 && i - start <= MOST_FLAG_LETTERS && points[start] in FLAG_LETTERS) start--
        var end = i
        while (end < points.lastIndex && end - i <= MOST_FLAG_LETTERS && points[end] in FLAG_LETTERS) end++
        return points[start] == BLACK_FLAG && points[end] == FLAG_END && end - start - 1 in 1..MOST_FLAG_LETTERS
    }

    fun toVisibleLine(text: String): String = toVisible(text).replace(LINE_BREAK, toMark('\n'.code, 1))

    private fun toVisible(act: MessagingAct): MessagingAct = when (act) {
        is MessagingAct.Tap -> act.copy(
            app = toVisible(act.app), chat = act.chat?.let(::toVisible), typedText = act.typedText?.let(::toVisible), element = act.element?.let(::toVisible),
        )
        is MessagingAct.Type -> act.copy(app = toVisible(act.app), chat = act.chat?.let(::toVisible), typedText = act.typedText?.let(::toVisible))
    }

    private fun toMark(point: Int, count: Int): String {
        val code = "U+%04X".format(point)
        return if (count == 1) "⟨$code⟩" else "⟨$code × $count⟩"
    }
}
