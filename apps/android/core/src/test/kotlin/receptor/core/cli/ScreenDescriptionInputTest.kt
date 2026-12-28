package receptor.core.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import receptor.core.cli.screen.ScreenDescriptionInput
import receptor.core.expected.CaseTable
import receptor.core.expected.ExpectedText

class ScreenDescriptionInputTest {
    private data class Node(val text: String?, val description: String?, val className: String?)
    private val options = listOf("text", "desc", "contains", "res", "at", "into", "id").map { Opt(it, "TEXT", "") } + Opt("gone", null, "")

    @Test fun namesTheTargetThatTheCommandActsOn() {
        val remembered = mapOf("n12" to Node("Cancel", null, "Button"), "n5" to Node("Notes", null, "EditText"))
        fun read(name: String, vararg argv: String): String? {
            val args = Args.parse(argv.toList(), options)
            val id = (ScreenDescriptionInput.parse(args).reference as? ScreenDescriptionInput.Reference.Id)?.value
            return describe(args, name, "Shop", remembered[id])?.let { "${it.title} | ${it.fields}" }
        }
        assertEquals("Tap “Cancel” (button) in Shop | [(On, “Cancel” (button))]", read("screen tap", "n12"))
        assertEquals("Tap “Pay” in Shop | [(On, “Pay”)]", read("screen tap", "n12", "--text", "Pay"))
        assertEquals("Tap a point in Shop | [(At, a point on the screen (1, 2))]", read("screen tap", "n12", "--at", "1,2"))
        assertEquals("Tap a point in Shop | [(At, a point on the screen (1, 2))]", read("screen tap", "--at", "1,2", "--text", "Cancel"))
        assertEquals("Swipe in Shop | [(Direction, up)]", read("screen scroll", "up"))
        assertEquals("Swipe in Shop | [(Direction, down)]", read("screen scroll", "down"))
        assertEquals("Swipe in Shop | [(Direction, up)]", read("screen scroll", "n12", "up"))
        assertEquals("Type in Shop | [(Into, “Notes” (field)), (Text, n12)]", read("screen type", "--id", "n5", "n12"))
        assertEquals("Type in Shop | [(Into, “Search”), (Text, n12)]", read("screen type", "--into", "Search", "n12"))
    }

    @Test fun keepsDescriptionWordsSelectorOrderAndPositionalFallbacks() {
        val cases = listOf(emptyList(), listOf("n1"), listOf("n1", "up"), listOf("down"), listOf("up"), listOf("home"), listOf(""), listOf("hello", "world"),
            listOf("--text=", "--desc=label"), listOf("--desc=label", "--contains=part"), listOf("--contains=part", "--res=id"), listOf("--res=id"),
            listOf("--at=1,2", "--text=label"), listOf("--at=bad"), listOf("--into=Field", "one", "two"), listOf("--id=n1", "text"), listOf("--gone", "words"))
        val nodes = listOf(null, Node("Save", null, "android.widget.Button"), Node("", "Description", "CheckBox"),
            Node(null, "Label", "EditText"), Node("a".repeat(61), null, null), Node("x", null, "CheckBoxButton"))
        val table = CaseTable("command", "arguments", "remembered", "app")
        for (name in listOf("tap", "type", "swipe", "scroll", "key", "dump", "find", "wait-for", "shot", "unknown")) {
            for (argv in cases) for (node in nodes) for (appName in listOf("Clock", "the app in front")) {
                val description = describe(Args.parse(argv, options), "screen $name", appName, node)
                assertNull(description?.change)
                table.add(description, name, argv, node, appName)
            }
        }
        ExpectedText.requireMatch(this, "screen-descriptions.txt", table.render())
    }

    private fun describe(a: Args, name: String, appName: String, node: Node?): Description? =
        ScreenDescriptionInput.parse(a).toDescription(name, appName,
            node?.let { ScreenDescriptionInput.Node.Present(it.text ?: it.description, it.className) } ?: ScreenDescriptionInput.Node.Missing)
}
