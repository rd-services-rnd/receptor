package app.receptor.broker

import app.receptor.uikit.check.DeviceCheckRun
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.approval.CallDial
import app.receptor.broker.approval.NotifReply
import app.receptor.broker.apps.AppIntent
import app.receptor.broker.apps.AppLaunch
import app.receptor.broker.apps.AppOpen
import app.receptor.broker.apps.AppStop
import app.receptor.broker.commands.AuditList
import app.receptor.broker.events.EventsList
import app.receptor.broker.events.EventsWait
import app.receptor.broker.events.TriggerAdd
import app.receptor.broker.health.HealthDaily
import app.receptor.broker.health.HealthDelete
import app.receptor.broker.health.HealthRead
import app.receptor.broker.health.HealthRecordTypes
import app.receptor.broker.health.HealthWrite
import app.receptor.broker.phone.ContentQuery
import app.receptor.broker.phone.LocFix
import app.receptor.broker.phone.LocGeofenceAdd
import app.receptor.broker.phone.LocGeofenceRemove
import app.receptor.broker.phone.LocHistory
import app.receptor.broker.phone.LocTrack
import app.receptor.broker.phone.NotifDismiss
import app.receptor.broker.phone.NotifList
import app.receptor.broker.phone.NotifRead
import app.receptor.broker.phone.NotifSnooze
import app.receptor.broker.phone.SensorRead
import app.receptor.broker.phone.SmsSend
import app.receptor.broker.phone.UpdateInstall
import app.receptor.broker.phone.AndroidUsageRecord
import app.receptor.broker.phone.UsageEvents
import app.receptor.broker.phone.UsageStats
import receptor.core.apps.UsageSummary
import app.receptor.broker.screen.ScreenFind
import app.receptor.broker.screen.ScreenKey
import app.receptor.broker.screen.ScreenSwipe
import app.receptor.broker.screen.ScreenTap
import app.receptor.broker.screen.ScreenType
import app.receptor.broker.screen.ScreenWaitFor
import receptor.core.cli.Reason
import android.app.Instrumentation
import android.os.Bundle
import android.util.Log
import kotlinx.coroutines.runBlocking
import receptor.core.Exit
import receptor.core.cli.Caller
import receptor.core.cli.Command
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Gate
import receptor.core.cli.Reasons

class CommandBoundaryInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    private val run = DeviceCheckRun(this)

    override fun onStart() {
        waitForIdleSync()
        val app = targetContext.applicationContext as BrokerApp
        runBlocking {
            run.check("Accessibility off") { check(!app.screen.isWatching) { "This check needs accessibility to be off" } }
            run.check("App labels") { AppLabelChecks.verify(app) }
            run.check("Health records") { HealthRecordChecks.verify() }
            run.check("Activity intents") { ActivityIntentChecks.verify() }
            run.check("Content queries") { ContentQueryChecks.verify() }
            run.check("Photo library") { PhotoLibraryChecks.verify(app) }
            run.check("Intent input") { check(IntentInputChecks.verify() == 39) }
            run.check("Refused service starts") { check(ServiceStartChecks.verify(app) == 3) }
            run.check("Screen descriptions") { check(ScreenDescriptionChecks.verify(app) == 9) }
            run.check("Geofences") { check(GeofenceChecks.verify(app) == 3) }
            run.check("Event sequence") { check(EventSeqChecks.verify(app) == 5) }
            run.check("Event recording") { check(EventRecordingChecks.verify(app) == 4) }
            run.check("Permission intents") { check(PermissionIntentChecks.verify() == 3) }
            run.check("Browser pages") { BrowserPageChecks.verify(app) }
            run.check("File links") { check(FileLinkChecks.verify(app) == 6) }
            run.check("Share claims") { check(ShareClaimChecks.verify(app) == 3) }
            run.check("Held links") { check(HeldLinkChecks.verify(app) == 5) }
            run.check("Status abilities") { check(StatusAbilitiesChecks.verify(app) == 2) }
            verify(app)
        }
        run.finish()
    }

    private suspend fun verify(app: BrokerApp) {
        val unavailable = "receptor screen key: ability-off: Android has turned off Receptor's screen access.\nhint: To ask for it, run receptor perms request screen --why \"<what you need it for>\".\n"
        checkCommand(ScreenTap(app), listOf("--at=bad"), Exit.USAGE, "receptor screen tap: points look like 540,1200\n")
        checkCommand(ScreenSwipe(app), listOf("bad", "bad", "--ms=bad"), Exit.USAGE, "receptor screen swipe: points look like 540,1200\n")
        checkCommand(ScreenType(app), listOf("nMissing"), Exit.USAGE,
            "receptor screen type: no element nMissing in your last 'receptor screen dump'; dump again\n")
        checkCommand(ScreenFind(app), emptyList(), Exit.USAGE,
            "receptor screen find: say what to find: --text, --contains, --desc or --res\n")
        checkCommand(ScreenWaitFor(app), listOf("--timeout=bad"), Exit.USAGE,
            "receptor screen wait-for: say what to wait for: --text, --contains or <text>\n")
        checkCommand(ScreenKey(app), listOf("Home"), Exit.DENIED, unavailable)
        checkCommand(ScreenFind(app), listOf("--nth=bad", "--json"), Exit.UNAVAILABLE,
            "{\"error\":\"paused\",\"message\":\"Paused for this check.\",\"exit\":69}\n",
            Gate { Reasons.fail(Reason.PAUSED, "Paused for this check.") })
        checkCommand(HealthWrite(app), emptyList(), Exit.USAGE,
            "receptor health write: missing record type (weight, body_fat, exercise or nutrition)\nRun 'receptor health write --help'.\n")
        checkCommand(HealthWrite(app), listOf("unknown", "--from=file"), Exit.USAGE,
            "receptor health write: can't write 'unknown'; writable types: weight, body_fat, exercise, nutrition\n")
        checkCommand(HealthRead(app), listOf("unknown", "--since=bad", "--limit=bad"), Exit.USAGE,
            "receptor health read: unknown type 'unknown'; see 'receptor health types'\n")
        checkCommand(HealthDelete(app), listOf("unknown", "--since=bad"), Exit.USAGE,
            "receptor health delete: can't write 'unknown'; writable types: weight, body_fat, exercise, nutrition\n")
        checkCommand(HealthDaily(app), emptyList(), Exit.USAGE,
            "receptor health daily: missing type (steps, distance, floors, active_calories, total_calories, exercise, sleep, heart_rate, resting_heart_rate, heart_rate_variability, vo2_max, weight, body_fat, nutrition, hydration)\nRun 'receptor health daily --help'.\n")
        checkCommand(HealthDaily(app), listOf("unknown", "--since=bad", "--until=bad"), Exit.USAGE,
            "receptor health daily: no daily totals for 'unknown'; use steps, distance, floors, active_calories, total_calories, exercise, sleep, heart_rate, resting_heart_rate, heart_rate_variability, vo2_max, weight, body_fat, nutrition, hydration\n")
        val isHealthAvailable = HealthRecordTypes.isAvailable(app)
        val healthCode = if (isHealthAvailable) Exit.DENIED else Exit.UNAVAILABLE
        fun healthRefusal(command: String, verb: String) = if (isHealthAvailable)
            "receptor health $command: ability-off: Receptor may not $verb weight.\nhint: The owner can choose it in Receptor, under Abilities, Health.\n"
            else "receptor health $command: Health Connect isn't available on this phone\n"
        checkCommand(HealthWrite(app), listOf("weight", "--from=file", "--kg=bad"), healthCode, healthRefusal("write", "write"))
        checkCommand(HealthRead(app), listOf("weight", "--since=bad", "--limit=bad"), healthCode, healthRefusal("read", "read"))
        checkCommand(HealthDelete(app), listOf("weight", "--since=bad", "--until=bad"), healthCode, healthRefusal("delete", "write"))
        checkCommand(HealthDaily(app), listOf("weight", "--since=bad", "--until=bad"), healthCode, healthRefusal("daily", "read"))
        checkCommand(SensorRead(app), listOf("missing-boundary-sensor", "--rate=bad", "--duration=bad"), Exit.USAGE,
            "receptor sensor read: no sensor 'missing-boundary-sensor'; see 'receptor sensor list'\n")
        checkCommand(SensorRead(app), emptyList(), Exit.USAGE,
            "receptor sensor read: missing sensor type\nRun 'receptor sensor read --help'.\n")
        val background = "unavailable: This command needs background location.\nhint: Use 'receptor loc fix' for the current location.\n"
        checkCommand(LocGeofenceAdd(app), listOf("--lat=bad", "--lon=bad"), Exit.UNAVAILABLE, "receptor loc geofence add: $background")
        checkCommand(LocTrack(app), listOf("--every=bad"), Exit.UNAVAILABLE, "receptor loc track: $background")
        checkCommand(LocGeofenceRemove(app), emptyList(), Exit.USAGE,
            "receptor loc geofence remove: missing place name\nRun 'receptor loc geofence remove --help'.\n")
        checkCommand(EventsList(app), listOf("--since=bad", "--limit=bad", "--match=bad"), Exit.USAGE,
            "receptor events list: 'bad' isn't a time like 2h, 2026-10-14, 2026-10-14T08:00 or 2026-10-14T08:00+11:00\nRun 'receptor events list --help'.\n")
        checkCommand(EventsList(app), listOf("--limit=bad", "--match=bad"), Exit.USAGE,
            "receptor events list: --limit needs a whole number, got 'bad'\nRun 'receptor events list --help'.\n")
        checkCommand(EventsWait(app), listOf("--since=bad", "--timeout=bad", "--match=bad"), Exit.USAGE,
            "receptor events wait: --since takes a sequence number here\n")
        checkCommand(EventsWait(app), listOf("--match=bad", "--limit=bad"), Exit.USAGE,
            "receptor events wait: 'bad' isn't key=value, key!=value or key~text\n")
        checkCommand(TriggerAdd(app), listOf("--run=x", "--webhook=http://invalid", "--match=bad"), Exit.USAGE,
            "receptor trigger add: --on is required\n")
        checkCommand(TriggerAdd(app), listOf("--on=cron:bad", "--run=x", "--match=bad", "--timeout=bad"), Exit.USAGE,
            "receptor trigger add: 'bad' isn't key=value, key!=value or key~text\n")
        checkCommand(TriggerAdd(app), listOf("--on=x", "--run=x", "--timeout=bad"), Exit.USAGE,
            "receptor trigger add: --timeout needs a whole number, got 'bad'\nRun 'receptor trigger add --help'.\n")
        checkCommand(AppLaunch(app), emptyList(), Exit.USAGE,
            "receptor app launch: missing package (see 'receptor app list')\nRun 'receptor app launch --help'.\n")
        checkCommand(AppStop(app), emptyList(), Exit.USAGE,
            "receptor app stop: missing package\nRun 'receptor app stop --help'.\n")
        checkCommand(AppOpen(app), emptyList(), Exit.USAGE,
            "receptor app open: missing URI\nRun 'receptor app open --help'.\n")
        checkCommand(AppIntent(app), listOf("--component=bad", "--extra=bad"), Exit.USAGE,
            "receptor app intent: --component is pkg/class\n")
        checkCommand(AppIntent(app), listOf("--component=p/.Main", "--extra=bad"), Exit.USAGE,
            "receptor app intent: --extra is key=value\n")
        checkCommand(UsageStats(app), listOf("--since=bad"), Exit.DENIED,
            "receptor usage stats: ability-off: Android has turned off Usage access for Receptor.\nhint: To ask for it, run receptor perms request usage --why \"<what you need it for>\".\n")
        checkCommand(UsageEvents(app), listOf("--since=bad"), Exit.DENIED,
            "receptor usage events: ability-off: Android has turned off Usage access for Receptor.\nhint: To ask for it, run receptor perms request usage --why \"<what you need it for>\".\n")
        checkCommand(UsageSummary({ AndroidUsageRecord(app) }, java.time.ZoneId::systemDefault), listOf("--since=bad"), Exit.DENIED,
            "receptor usage summary: ability-off: Android has turned off Usage access for Receptor.\nhint: To ask for it, run receptor perms request usage --why \"<what you need it for>\".\n")
        checkCommand(LocHistory(app), listOf("--since=bad", "--limit=bad"), Exit.USAGE,
            "receptor loc history: 'bad' isn't a time like 2h, 2026-10-14, 2026-10-14T08:00 or 2026-10-14T08:00+11:00\nRun 'receptor loc history --help'.\n")
        checkCommand(ContentQuery(app), emptyList(), Exit.USAGE,
            "receptor content query: missing content URI (see 'receptor content uris')\nRun 'receptor content query --help'.\n")
        checkCommand(ContentQuery(app), listOf("https://contacts", "--limit=bad"), Exit.USAGE,
            "receptor content query: --limit needs a whole number, got 'bad'\nRun 'receptor content query --help'.\n")
        checkCommand(ContentQuery(app), listOf("content://contacts", "--limit=bad"), Exit.USAGE,
            "receptor content query: content query doesn't read this. Use receptor contacts search and receptor contacts get.\nRun 'receptor content query --help'.\n")
        checkCommand(AuditList(app), listOf("--since=", "--limit=bad"), Exit.USAGE,
            "receptor audit list: --since isn't supported here yet; use --limit\n")
        checkCommand(UpdateInstall { app.installSource }, listOf("--from-stdin"), Exit.USAGE,
            "receptor update install: --file is required\nRun 'receptor update install --help'.\n")
        checkCommand(UpdateInstall { app.installSource }, listOf("--file="), Exit.USAGE,
            "receptor update install: run it through the receptor command: --file PATH\nRun 'receptor update install --help'.\n")
        checkCommand(NotifRead(app), emptyList(), Exit.USAGE,
            "receptor notif read: missing notification id (from 'receptor notif list')\nRun 'receptor notif read --help'.\n")
        checkCommand(NotifSnooze(app), listOf("missing", "bad"), Exit.DENIED,
            "receptor notif snooze: ability-off: Android has turned off Receptor's notification access.\nhint: To ask for it, run receptor perms request notifications --why \"<what you need it for>\".\n")
        checkCommand(NotifDismiss(app), emptyList(), Exit.DENIED,
            "receptor notif dismiss: ability-off: Android has turned off Receptor's notification access.\nhint: To ask for it, run receptor perms request notifications --why \"<what you need it for>\".\n")
        checkCommand(NotifList(app), listOf("--since=bad"), Exit.USAGE,
            "receptor notif list: 'bad' isn't a time like 2h, 2026-10-14, 2026-10-14T08:00 or 2026-10-14T08:00+11:00\nRun 'receptor notif list --help'.\n")
        checkCommand(SmsSend(app), emptyList(), Exit.USAGE,
            "receptor sms send: missing recipient (name or number)\nRun 'receptor sms send --help'.\n")
        checkCommand(CallDial(app), emptyList(), Exit.USAGE,
            "receptor call dial: missing who to call\nRun 'receptor call dial --help'.\n")
        checkCommand(NotifReply(app), emptyList(), Exit.USAGE,
            "receptor notif reply: missing notification id\nRun 'receptor notif reply --help'.\n")
        checkCommand(NotifReply(app), listOf("missing"), Exit.USAGE,
            "receptor notif reply: missing reply text\n")
        checkCommand(NotifReply(app), listOf("missing", " "), Exit.USAGE,
            "receptor notif reply: missing reply text\n")
        checkCommand(NotifReply(app), listOf("missing", "text"), Exit.DENIED,
            "receptor notif reply: ability-off: Android has turned off Receptor's notification access.\nhint: To ask for it, run receptor perms request notifications --why \"<what you need it for>\".\n")
        val locationHint = "${app.prefs.ownerName} can allow it in Receptor, under Abilities.".replaceFirstChar { it.uppercase() }
        checkCommand(LocFix(app), listOf("--power=bad", "--timeout=bad"), Exit.DENIED,
            "receptor loc fix: ability-off: Android hasn't given Receptor access to location.\nhint: $locationHint\n")
        checkCommand(LocFix(app), listOf("--power=bad", "--timeout=bad", "--json"), Exit.UNAVAILABLE,
            "{\"error\":\"paused\",\"message\":\"Paused for this check.\",\"exit\":69}\n",
            Gate { Reasons.fail(Reason.PAUSED, "Paused for this check.") })

    }

    private suspend fun checkCommand(
        command: Command,
        rest: List<String>,
        code: Int,
        stderr: String,
        gate: Gate = Gate { null },
    ) = run.check("${command.name} $rest") {
        val io = RecordingIo()
        val registry = CommandRegistry({ Log.w("ReceptorCommands", it) }, gate).apply { add(command) }
        val actual = registry.dispatch(command.name.split(' ') + rest, Caller("boundary-test", "Test", ""), io)
        check(actual == code) { "${command.name}: expected exit $code, got $actual with ${io.stderr}" }
        check(io.stderr.toString() == stderr) { "${command.name}: unexpected stderr ${io.stderr}" }
        check(io.stdout.isEmpty()) { "${command.name}: unexpected stdout" }
    }
}
