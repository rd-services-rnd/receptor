package app.receptor.broker.modules

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.BrokerApp
import app.receptor.broker.commands.BrokerCommands
import app.receptor.broker.PathIo
import app.receptor.broker.screen.ScreenKey
import kotlinx.coroutines.runBlocking
import receptor.core.Exit
import receptor.core.abilities.AbilityChoice
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Gate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class CommandFeaturesTest : ModuleTestBase() {
    private val app = BrokerApp().also { app ->
        BrokerApp::class.java.getDeclaredField("modules").apply { isAccessible = true }.set(app, modules)
    }
    private val registry = BrokerCommands.registry(app, gate = Gate { null })

    private class Answer(val exit: Int, val out: String, val err: String)

    private suspend fun dispatch(vararg argv: String): Answer {
        val io = PathIo(emptyMap())
        val exit = registry.dispatch(argv.toList(), Caller("agent", "Agent", ""), io)
        return Answer(exit, io.out.toString(), io.err.toString())
    }

    private suspend fun listHelpGroups(): List<String> = dispatch("help").out.lines()
        .dropWhile { it != "Groups:" }.drop(1).takeWhile { it.isNotBlank() }.map { it.trim().substringBefore(' ') }

    private suspend fun assertScreenCommandsAreUnknown() {
        val answer = dispatch("screen", "app", "--help")
        assertEquals(Exit.USAGE, answer.exit)
        assertEquals("receptor: unknown command 'screen'. Run 'receptor help'.\n", answer.err)
        assertFalse("screen" in listHelpGroups())
    }

    @Test fun withNoModuleHelpListsEveryGroupButThoseAModuleBrings() = runBlocking<Unit> {
        assertEquals(
            listOf(
                "status", "audit", "perms", "skill", "doctor", "files", "job", "content", "contacts", "calendar", "notif", "media", "cam", "photos", "loc", "sensor",
                "usage", "health", "app", "call", "tel", "events", "trigger", "batch", "update",
            ),
            listHelpGroups(),
        )
    }

    @Test fun screenCommandsFollowTheScreenModuleBeingTurnedOnAndOff() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        assertScreenCommandsAreUnknown()

        approve(SCREEN)

        assertEquals(Exit.OK, dispatch("screen", "app", "--help").exit)
        assertTrue("screen" in listHelpGroups())
        assertTrue(dispatch("help", "screen").out.contains("screen app"))

        assertTrue(modules.turnOff(SCREEN))

        assertScreenCommandsAreUnknown()
    }

    @Test fun aScreenCommandIsRefusedWhileTheScreenAbilityIsOff() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        approve(SCREEN)
        val screen = CommandRegistry({}, { call -> Abilities.check(call, app.features, "Sam", { AbilityChoice.build(false, true) }) {} })
            .apply { add(ScreenKey(app)) }
        val io = PathIo(emptyMap())

        assertEquals(Exit.DENIED, screen.dispatch(listOf("screen", "key", "back"), Caller("agent", "Agent", ""), io))

        assertEquals("receptor screen key: ability-off: Screen is off.\nhint: Sam can turn it on in Receptor, under Abilities, Screen. Receptor has shown them that you tried.\n", io.err.toString())
    }
}
