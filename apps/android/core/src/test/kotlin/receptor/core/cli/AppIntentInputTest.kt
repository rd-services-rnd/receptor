package receptor.core.cli

import receptor.core.Exit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AppIntentInputTest {
    private fun args(vararg values: String) = Args.parse(values.toList(), listOf("component", "extra", "action", "data", "type", "package", "category").map { Opt(it, "VALUE", "") } + Opt("chooser", null, ""))
    private fun component(args: Args): Pair<String, String>? = when (val input = AppIntentInput.parse(args) {}.component.getOrThrow()) {
        AppIntentInput.Component.Default -> null
        is AppIntentInput.Component.Explicit -> input.packageName to input.className
    }
    private fun extras(args: Args) = AppIntentInput.parse(args) {}.extras.getOrThrow().map { it.key to it.value }

    @Test fun keepsRelativeClassesEmptyPartsAndAdditionalSlashes() {
        assertEquals(null, component(args()))
        for ((text, expected) in listOf("pkg/.Main" to ("pkg" to "pkg.Main"), "pkg/Main" to ("pkg" to "Main"), "/" to ("" to ""), "p/c/d" to ("p" to "c/d"))) {
            assertEquals(expected, component(args("--component=$text")))
        }
        assertEquals("last" to "C", component(args("--component=bad", "--component=last/C")))
        for (text in listOf("", "pkg", "pkg.Class")) {
            val failure = assertFailsWith<CommandFailure> { component(args("--component=$text")) }
            assertEquals(Exit.USAGE, failure.code)
            assertEquals("--component is pkg/class", failure.message)
        }
    }

    @Test fun `a component in another app than the named package is refused`() {
        val failure = assertFailsWith<CommandFailure> { component(args("--package=com.maps", "--component=com.bank/.Transfer")) }
        assertEquals(Exit.USAGE, failure.code)
        assertEquals("--package and --component name different apps", failure.message)
        assertEquals("com.bank" to "com.bank.Transfer", component(args("--package=com.bank", "--component=com.bank/.Transfer")))
    }

    @Test fun keepsEmptyKeysValuesDuplicatesAndAdditionalEquals() {
        assertEquals(emptyList(), extras(args()))
        assertEquals(listOf("" to "", "key" to "a=b", "key" to "last"), extras(args("--extra==", "--extra=key=a=b", "--extra=key=last")))
        val failure = assertFailsWith<CommandFailure> { extras(args("--extra=good=value", "--extra=bad")) }
        assertEquals(Exit.USAGE, failure.code)
        assertEquals("--extra is key=value", failure.message)
    }
    @Test fun keepsDefaultsOptionalTextCategoriesAndDescriptionTarget() {
        val defaults = AppIntentInput.parse(args()) {}
        assertEquals("android.intent.action.VIEW", defaults.action)
        assertEquals(null, defaults.data)
        assertEquals(null, defaults.mimeType)
        assertEquals(null, defaults.packageName)
        assertEquals(null, defaults.namedPackage)
        assertEquals(false, defaults.isChooser)
        val input = AppIntentInput.parse(args("--action=", "--data=bad uri", "--type=", "--package=", "--component=p/.Main", "--category=one", "--category=one", "--chooser")) {}
        assertEquals("", input.action)
        assertEquals("bad uri", input.data)
        assertEquals("", input.mimeType)
        assertEquals("", input.packageName)
        assertEquals("", input.namedPackage)
        assertEquals(listOf("one", "one"), input.categories)
        assertEquals(true, input.isChooser)
        assertEquals("p", AppIntentInput.parse(args("--component=p/.Main")) {}.namedPackage)
    }

    @Test fun keptFailuresRecordStableEventsAndStayDeferred() {
        val events = mutableListOf<String>()
        val input = AppIntentInput.parse(args("--component=private", "--extra=private"), events::add)
        assertEquals(true, input.component.isFailure)
        assertEquals(true, input.extras.isFailure)
        assertEquals(List(2) { "Invalid command arguments" }, events)
    }
}

