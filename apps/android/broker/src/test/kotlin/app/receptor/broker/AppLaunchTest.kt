package app.receptor.broker

import app.receptor.broker.apps.AppGate
import app.receptor.broker.apps.AppIntent
import app.receptor.broker.apps.AppLaunch
import app.receptor.broker.apps.AppOpen
import app.receptor.broker.apps.ApprovedActivity
import app.receptor.broker.apps.requireLaunchTarget
import app.receptor.broker.pin.UnlockWay
import receptor.core.apps.SystemPackages
import kotlinx.coroutines.runBlocking
import receptor.core.modules.screen.ScreenCall
import receptor.core.Exit
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Gate
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AppLaunchTest {
    @Test fun `launcher taps stay forbidden and point to direct launch through Screen`() {
        val source = BrokerSourceTree.get("AppGate.kt").readText()
        val refusal = source.substringAfter("if (isSystemSurface(app, pkg))").substringBefore("}")
        assertEquals(77, Reason.NEVER.exit)
        assertTrue("Reason.NEVER" in refusal)
        assertTrue("With Receptor Screen enabled, use `receptor app launch <package>` for an app or `receptor app open <uri>` for a link." in refusal)
    }

    @Test fun `an unresolved destination is not a missing foreground app`() {
        assertEquals("example.app", requireLaunchTarget("example.app"))
        val error = assertFailsWith<CommandFailure> { requireLaunchTarget(null) }
        assertEquals(Reason.UNAVAILABLE, error.refusal)
        assertEquals(69, error.code)
        assertEquals("Android couldn't choose an app to open.", error.message)
        assertEquals("Specify the app with --package <package>.", error.hint)
    }

    @Test fun `launch and link commands check readiness before waiting for app approval and again before starting`() {
        val source = BrokerSourceTree.get("AppCommands.kt").readText()
        for (command in listOf("AppLaunch", "AppOpen", "AppIntent")) {
            val body = source.substringAfter("class $command").substringBefore("class ")
            assertTrue("requireLaunchReady(app)" in body.substringBefore("AppGate.admit("), command)
            assertTrue("startApprovedActivity(app, call, intent" in body.substringAfter("AppGate.admit("), command)
        }
        val start = source.substringAfter("private suspend fun startApprovedActivity(").substringBefore("app.startActivity(")
        assertTrue("requireLaunchReady(app)" in start)
    }

    @Test fun `a successful send must bring the requested app to the front`() = runBlocking {
        val observed = mutableListOf<String?>()
        val sent = mutableListOf<String>()
        val registry = CommandRegistry({}, Gate { null }).apply {
            add(AppLaunch({ null }) { _, pkg ->
                ApprovedActivity.open(false, pkg, { error("unexpected direct launch") }, {
                    observed.removeFirstOrNull()
                }) { _, request -> sent += request.packageName }
            })
        }
        val io = ScreenCommandRoutingTest.RecordingIo()
        suspend fun attempt() = registry.dispatch(listOf("app", "launch", "example.app"), Caller("a", "Agent", ""), io)
        observed += "other.app"
        assertEquals(Exit.UNAVAILABLE, attempt())
        assertTrue("couldn't confirm" in io.errors.toString())
        observed.addAll(listOf(null, "example.app", "example.app"))
        assertEquals(Exit.OK, attempt())
        assertEquals(listOf("example.app", "example.app"), sent)
    }

    @Test fun aDirectStartCannotSucceedWhileThePreviousAppStaysInFront() = runBlocking {
        val registry = CommandRegistry({}, Gate { null }).apply {
            add(AppLaunch({ null }) { _, pkg ->
                ApprovedActivity.open(true, pkg, {}, { "previous.app" }) { _, _ -> error("unexpected send") }
            })
        }
        val io = ScreenCommandRoutingTest.RecordingIo()
        assertEquals(Exit.UNAVAILABLE, registry.dispatch(listOf("app", "launch", "example.app"), Caller("a", "Agent", ""), io))
        assertTrue("couldn't confirm" in io.errors.toString())
    }

    @Test fun `a launch that didn't show while the phone is locked says so`() = runBlocking {
        val locked = UnlockWay.NOT_IN_MODE.toLockedFailure("Sam")
        val failure = assertFailsWith<CommandFailure> {
            ApprovedActivity.open(false, "example.app", {}, { SystemPackages.SYSTEM_UI }, findLockedFailure = { locked }) { _, _ -> }
        }
        assertEquals(Reason.LOCKED, failure.refusal)
        assertEquals("The phone is locked.", failure.message)
        assertEquals("Ask Sam to unlock it.", failure.hint)
    }

    @Test fun aSingleTransientWindowIsNotAConfirmedLaunch() = runBlocking {
        var first = true
        val failure = assertFailsWith<CommandFailure> {
            ApprovedActivity.open(false, "example.app", {}, {
                if (first) "example.app".also { first = false } else "previous.app"
            }) { _, _ -> }
        }
        assertEquals(Reason.UNAVAILABLE, failure.refusal)
    }

    @Test fun `only the background path sends the approved package to Screen`() = runBlocking {
        val launches = mutableListOf<String>()
        for (foreground in listOf(false, true)) {
            ApprovedActivity.open(foreground, "example.app", { launches.add("direct") }, { "example.app" }) { op, args ->
                assertEquals(ScreenCall.OPEN_ACTIVITY, op)
                launches.add(op.encodeRequest(args))
            }
        }
        assertEquals(listOf("""{"package":"example.app"}""", "direct"), launches)
    }

    @Test fun `refusal never retries a launch outside Screen`() = runBlocking {
        var attempts = 0
        assertFailsWith<IllegalStateException> {
            ApprovedActivity.open(false, "example.app", { attempts++ }, { error("no send") }) { _, _ ->
                attempts++
                error("refused")
            }
        }
        assertEquals(1, attempts)
    }
}
