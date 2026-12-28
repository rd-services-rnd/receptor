package receptor.core.doctor

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.Exit
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.FakeIo
import receptor.core.cli.Gate
import receptor.core.cli.Tier
import kotlin.test.Test
import kotlin.test.assertEquals

class DoctorTest {
    private val caller = Caller("c1", "Test", "g")
    private val samsung = DeviceFacts("samsung", "samsung", "SM-S921B", "14", 34, "2026-09-01")
    private val facts = DoctorFixtures.healthy(samsung).copy(
        receptor = AppFacts(isBatteryUnrestricted = false, StandbyBucket.WORKING_SET, BackgroundRestriction.UNKNOWN),
        childProcesses = ChildProcessLimit.LIMITED,
    )

    private fun registry(facts: DoctorFacts = this.facts) = CommandRegistry({}, Gate { null }).apply { add(Doctor { facts }) }

    @Test fun isATierZeroCommand() {
        assertEquals(Tier.METADATA, Doctor { facts }.tier)
    }

    @Test fun printsOneShareableReport() = runTest {
        val io = FakeIo()
        assertEquals(Exit.OK, registry().dispatch(listOf("doctor"), caller, io))
        assertEquals(
            """
            Receptor doctor
            Phone: samsung SM-S921B, Samsung (One UI)
            Battery limit on this phone: Sleeping apps and Deep sleeping apps

            [ok] Android 14 (API 34), security patch 2026-09-01
            [problem] Receptor: battery optimisation is on, so Android may stop it in the background
              Fix: Settings > Battery > Background usage limits: take both Receptor apps out of Sleeping and Deep sleeping apps, and turn off Put unused apps to sleep.
              Settings action: android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS
            [unknown] Receptor: Receptor can't read whether background activity is restricted
              Fix: App info > Receptor > Battery: check it isn't set to Restricted.
              Settings action: android.settings.APPLICATION_DETAILS_SETTINGS
            [ok] Receptor: standby bucket is working set
            [ok] Receptor's connection is running; last report 30s ago
            [ok] Accessibility service is on and running
            [ok] Notification access is on and running
            [ok] One UI has no autostart switch; Background usage limits covers it
            [attention] Android stops agents' programs past 32 child processes
              Fix: Developer options > Disable child process restrictions: turn it on.
              Settings action: android.settings.APPLICATION_DEVELOPMENT_SETTINGS

            6 ok, 1 attention, 1 problem, 1 unknown

            """.trimIndent(),
            io.out.toString(),
        )
    }

    @Test fun theConnectionFindingNamesReceptorsConnectionInEveryState() {
        val cases = listOf(
            ShellCondition.Paused to "Receptor's connection is stopped while Receptor is paused",
            ShellCondition.StartFailed("port in use") to "Receptor's connection couldn't start: port in use",
            ShellCondition.Starting to "Receptor's connection hasn't reported since Receptor started",
            ShellCondition.Silent(null) to "Receptor's connection hasn't reported since Receptor started",
            ShellCondition.Silent(600_000) to "Receptor's connection is running, but its last report 10m ago",
            ShellCondition.NotRunning(30_000) to "Receptor's connection is not running; last report 30s ago",
            ShellCondition.Reporting(30_000) to "Receptor's connection is running; last report 30s ago",
        )
        for ((condition, detail) in cases) {
            val finding = DoctorRules.listFindings(facts.copy(shell = condition)).single { it.check == Check.SHELL_RUNNING }
            assertEquals(detail, finding.detail)
        }
    }

    @Test fun jsonHasAStableShape() = runTest {
        val io = FakeIo()
        registry().dispatch(listOf("doctor", "--json"), caller, io)
        val json = Json.parseToJsonElement(io.out.toString()).jsonObject
        assertEquals(
            listOf("vendor", "manufacturer", "model", "android", "sdk", "security_patch", "battery_limit", "findings", "ok", "attention", "problem", "unknown"),
            json.keys.toList(),
        )
        assertEquals("samsung", json.getValue("vendor").jsonPrimitive.content)
        val findings = (json.getValue("findings") as JsonArray).map { it as JsonObject }
        assertEquals(setOf("check", "status", "detail", "advice", "settings_action"), findings.flatMap { it.keys }.toSet())
        val battery = findings.single { it.getValue("check").jsonPrimitive.content == "receptor.battery" }
        assertEquals("problem", battery.getValue("status").jsonPrimitive.content)
        assertEquals("android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS", battery.getValue("settings_action").jsonPrimitive.content)
        assertEquals(1, json.getValue("problem").jsonPrimitive.content.toInt())
    }

    @Test fun aVendorScreenIsGivenAsAComponent() = runTest {
        val io = FakeIo()
        registry(DoctorFixtures.healthy(DeviceFacts("Xiaomi", "Redmi", "23090RA98G", "14", 34, "2026-08-01"))).dispatch(listOf("doctor", "--json"), caller, io)
        val autostart = (Json.parseToJsonElement(io.out.toString()).jsonObject.getValue("findings") as JsonArray)
            .map { it.jsonObject }.single { it.getValue("check").jsonPrimitive.content == "autostart" }
        assertEquals(SettingsScreen.XIAOMI_AUTOSTART.target, autostart.getValue("settings_component").jsonPrimitive.content)
    }
}
