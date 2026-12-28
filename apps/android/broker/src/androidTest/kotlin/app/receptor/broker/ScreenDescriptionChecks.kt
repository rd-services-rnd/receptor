package app.receptor.broker

import app.receptor.broker.screen.ScreenApp
import app.receptor.broker.screen.ScreenFind
import app.receptor.broker.screen.ScreenMemory
import app.receptor.broker.screen.ScreenNode
import app.receptor.broker.screen.ScreenScroll
import app.receptor.broker.screen.ScreenTap
import app.receptor.broker.screen.ScreenType
import app.receptor.broker.screen.ScreenWaitFor
import receptor.core.modules.screen.Bounds
import receptor.core.modules.screen.Node
import receptor.core.cli.Args
import receptor.core.cli.Call
import receptor.core.cli.Caller
import receptor.core.cli.Command
import receptor.core.cli.Description
import receptor.core.cli.Io
import receptor.core.files.PathKindResult

object ScreenDescriptionChecks {
    fun verify(app: BrokerApp): Int {
        fun checkDescription(command: Command, argv: List<String>, expected: Description?, admittedPackages: List<String> = emptyList()) {
            val call = Call(command, Args.parse(argv, command.allOptions()), Caller("description-check", "Test", ""), UnusedIo, recordInputFailure = {})
            admittedPackages.forEach(call::recordAdmittedPackage)
            check(command.describe(call) == expected) { "Screen description changed: ${command.name}" }
        }
        val front = "the app in front"
        checkDescription(ScreenTap(app), listOf("--at=1,2", "--text=Timer"), Description("Tap a point in $front",
            listOf("At" to "a point on the screen (1, 2)"), done = "Tapped a point in $front", app = front))
        checkDescription(ScreenType(app), listOf("n1", "one", "two"), Description("Type in $front", listOf("Text" to "one two"), done = "Typed in $front", app = front))
        checkDescription(ScreenType(app), listOf("--into=Label", "one", "two"), Description("Type in $front", listOf("Into" to "“Label”", "Text" to "one two"), done = "Typed in $front", app = front))
        checkDescription(ScreenScroll(app), listOf("up"), Description("Swipe in $front", listOf("Direction" to "up"), done = "Scrolled up in $front", app = front))
        checkDescription(ScreenFind(app), listOf("word"), Description("Look for “word” in $front", done = "Looked for “word” in $front", app = front))
        checkDescription(ScreenWaitFor(app), listOf("--gone", "--text=word"), Description("Wait for “word” to go in $front", done = "Waited for “word” to go in $front", app = front))
        val node = Node(1, null, app.packageName, Bounds(0, 0, 0, 0), emptySet(), text = "Save", className = "android.widget.Button")
        ScreenMemory.put("description-check", mapOf("n1" to ScreenNode(node)))
        try {
            checkDescription(ScreenTap(app), listOf("n1"), Description("Tap “Save” (button) in Receptor", listOf("On" to "“Save” (button)"),
                done = "Tapped “Save” (button) in Receptor", app = "Receptor"))
        } finally {
            ScreenMemory.put("description-check", emptyMap())
        }
        checkDescription(ScreenApp(app), emptyList(), null)
        checkDescription(ScreenTap(app), listOf("--at=1,2"), Description("Tap a point in Receptor",
            listOf("At" to "a point on the screen (1, 2)"), done = "Tapped a point in Receptor", app = "Receptor"),
            admittedPackages = listOf(app.packageName, "com.android.systemui"))
        return 9
    }

    private object UnusedIo : Io {
        override val clock = receptor.core.Clock { 0 }
        override val cwd = "/data/local/tmp"
        override val home = "/data/local/tmp"
        override suspend fun out(text: String): Unit = error("Unexpected output")
        override suspend fun err(text: String): Unit = error("Unexpected error")
        override suspend fun stdin(): ByteArray = error("Unexpected stdin")
        override suspend fun copyStdin(to: java.io.OutputStream, limit: receptor.core.cli.StdinLimit): Long = error("Unexpected stdin")
        override suspend fun writeFile(path: String, data: ByteArray): String = error("Unexpected write")
        override suspend fun readPathKind(path: String): PathKindResult = error("Unexpected path check")
    }
}
