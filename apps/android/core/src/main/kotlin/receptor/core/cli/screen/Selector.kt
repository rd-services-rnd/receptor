package receptor.core.cli.screen

import receptor.core.cli.Args
import receptor.core.cli.Opt

data class Selector(
    val text: String? = null,
    val contains: String? = null,
    val desc: String? = null,
    val res: String? = null,
    val role: String? = null,
    val nth: Int? = null,
) {
    val empty get() = text == null && contains == null && desc == null && res == null

    fun describe(): String = buildString {
        text?.let { append("says \"").append(it).append('"') }
        contains?.let { append("contains \"").append(it).append('"') }
        desc?.let { append("is labelled \"").append(it).append('"') }
        res?.let { append("has id ").append(it) }
        role?.let { append(" (").append(it).append(')') }
    }

    companion object {
        val OPTIONS = listOf(
            Opt("text", "TEXT", "the element whose text is exactly this (ignoring case)"),
            Opt("contains", "TEXT", "the element whose text contains this"),
            Opt("desc", "LABEL", "the element with this accessibility label"),
            Opt("res", "ID", "the element with this resource ID"),
            Opt("role", "ROLE", "narrow to button, field, checkbox, switch, text or image"),
            Opt("nth", "N", "the Nth match, counting from 1, when several match"),
        )

        fun parse(args: Args) = Selector(
            args.opt("text"), args.opt("contains"), args.opt("desc"), args.opt("res"),
            args.opt("role"), args.int("nth"),
        )
    }
}
