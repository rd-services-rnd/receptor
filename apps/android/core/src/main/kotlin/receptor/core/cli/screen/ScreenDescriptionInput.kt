package receptor.core.cli.screen

import receptor.core.cli.Args
import receptor.core.cli.ArgumentParser
import receptor.core.cli.CommandFlag
import receptor.core.cli.Description

class ScreenDescriptionInput private constructor(
    val reference: Reference,
    val isAll: Boolean,
    private val bySelector: String?,
    private val at: String?,
    private val field: String?,
    private val typedText: String,
    private val direction: String,
    private val key: String,
    private val isGone: Boolean,
) {
    sealed interface Reference {
        data object None : Reference
        class Id(val value: String) : Reference
    }

    sealed interface Node {
        data object Missing : Node
        class Present(val text: String?, val className: String?) : Node
    }

    fun toDescription(name: String, appName: String, node: Node): Description? {
        val kind = (node as? Node.Present)?.className?.substringAfterLast('.')?.lowercase()?.let {
            when { it.contains("button") -> "button"; it.contains("edittext") -> "field"; it.contains("checkbox") -> "check box"; else -> null }
        }
        val on = (node as? Node.Present)?.let { n -> n.text?.takeIf { it.isNotBlank() }?.take(MAX_TARGET_TEXT)?.let { "“$it”" + (kind?.let { k -> " ($k)" } ?: "") } } ?: bySelector
        return when (name) {
            "screen tap" -> {
                val fields = if (at != null) listOf("At" to "a point on the screen (${at.replace(",", ", ")})") else listOfNotNull(on?.let { "On" to it })
                val what = if (at != null) "a point" else on
                Description(if (what != null) "Tap $what in $appName" else "Tap in $appName", fields,
                    done = if (what != null) "Tapped $what in $appName" else "Tapped in $appName", app = appName)
            }
            "screen type" -> {
                val into = field ?: on
                Description("Type in $appName", listOfNotNull(into?.let { "Into" to it }, "Text" to typedText),
                    done = "Typed in $appName", app = appName)
            }
            "screen swipe" -> Description("Swipe in $appName", done = "Swiped in $appName", app = appName)
            "screen scroll" -> {
                Description("Swipe in $appName", listOf("Direction" to direction), done = "Scrolled $direction in $appName", app = appName)
            }
            "screen key" -> {
                Description("Press $key", done = "Pressed $key", app = appName)
            }
            "screen dump" -> Description("Read the screen", done = "Read the screen in $appName", app = appName)
            "screen find", "screen wait-for" -> {
                val what = bySelector ?: (reference as? Reference.Id)?.value?.takeIf { node is Node.Missing && it.isNotBlank() }?.let { "“$it”" } ?: "something"
                if (name == "screen find") Description("Look for $what in $appName", done = "Looked for $what in $appName", app = appName)
                else if (isGone) Description("Wait for $what to go in $appName", done = "Waited for $what to go in $appName", app = appName)
                else Description("Wait for $what in $appName", done = "Waited for $what in $appName", app = appName)
            }
            "screen shot" -> Description("Take a screenshot", done = "Took a screenshot of $appName", app = appName)
            else -> null
        }
    }

    companion object {
        const val MAX_TARGET_TEXT = 60
        val ARGUMENTS = ArgumentParser { args, _ -> parse(args) }

        fun parse(args: Args): ScreenDescriptionInput {
            val first = args.positionals.firstOrNull()
            val into = args.opt("into")
            val bySelector = args.opt("text")?.let { "“$it”" } ?: args.opt("desc")?.let { "“$it”" }
                ?: args.opt("contains")?.let { "something with “$it”" } ?: args.opt("res")?.let { "the element $it" }
            val at = args.opt("at")
            val isTargetNamedByOption = at != null || bySelector != null || into != null
            val elementId = if (isTargetNamedByOption) null else args.opt("id") ?: first
            return ScreenDescriptionInput(
                elementId?.let(Reference::Id) ?: Reference.None,
                args.flag(CommandFlag.ALL.option),
                bySelector,
                at,
                into?.let { "“$it”" },
                (if (into != null || args.opt("id") != null) args.positionals else args.positionals.drop(1)).joinToString(" "),
                (if (first == "up" || first == "down") first else args.positionals.getOrNull(1)) ?: "down",
                first.orEmpty().replaceFirstChar { it.uppercase() },
                args.flag("gone"),
            )
        }
    }
}
