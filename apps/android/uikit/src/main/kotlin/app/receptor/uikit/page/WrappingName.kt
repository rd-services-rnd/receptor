package app.receptor.uikit.page

private const val LINE_BREAK_CHANCE = "\u200B"
private val separators = Regex("[._]")

fun toWrappingName(name: String): String = name.replace(separators) { it.value + LINE_BREAK_CHANCE }
