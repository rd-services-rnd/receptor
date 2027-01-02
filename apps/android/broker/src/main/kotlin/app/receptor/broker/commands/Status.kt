package app.receptor.broker.commands

import android.app.NotificationManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import android.provider.Settings
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.risk.Risks
import app.receptor.broker.connection.ProcessExits
import app.receptor.broker.apps.hasRestrictions
import app.receptor.broker.phone.BuildInfo
import app.receptor.broker.pin.StatusPins
import app.receptor.broker.pin.UnlockWay
import app.receptor.broker.storage.Prefs
import app.receptor.broker.ui.screens.setup.batteryFree
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Exit
import receptor.core.android.BatteryInput
import receptor.core.apps.AppLabels.Fallback
import receptor.core.cli.Call
import receptor.core.cli.Caller
import receptor.core.cli.Command
import receptor.core.cli.CommandFlag
import receptor.core.cli.Opt
import receptor.core.cli.Tier
import receptor.core.cli.Times
import receptor.core.doctor.ChildProcessLimit
import receptor.core.doctor.StandbyBucket
import receptor.core.features.Feature
import receptor.core.features.Features
import receptor.core.modules.pin.LockScreenPin
import receptor.core.policy.AgentRecord
import receptor.core.policy.CameraAccess
import receptor.core.policy.AgentStatus
import receptor.core.policy.ModeText
import receptor.core.shared.PhotoSearchSettings

class Status internal constructor(
    private val findAgent: (String) -> AgentRecord?,
    private val isAgentPaused: (String) -> Boolean,
    private val readPhone: suspend (Caller?) -> Phone,
    private val readLabel: (String) -> String,
    private val readHealth: () -> JsonObject,
) : Command() {
    constructor(app: BrokerApp) : this(
        findAgent = { OwnerPermissions.findAgent(app, it) },
        isAgentPaused = { app.agentPauses.isPaused(it) },
        readPhone = { Companion.readPhone(app, it) },
        readLabel = { app.labels.readOrUsePackageName(it, Fallback.ANY_FAILURE) },
        readHealth = { Companion.readHealth(app) },
    )

    internal class Phone(
        val isPaused: Boolean,
        val owner: String,
        val features: Features,
        val rules: Map<String, Prefs.AppRule>,
        val hasFullAccess: Boolean,
        val pins: String?,
        val screenUnlock: String?,
        val offAbilities: List<String>,
        val abilities: String,
        val photoSearch: String = PhotoSearchSettings().toStatusLine(),
    )

    override val arguments = CommandFlag.ALL.parser
    override val name = AgentStatus.COMMAND
    override val summary = "What you may do right now, what will ask, and the phone's health"
    override val tier = Tier.METADATA
    override val options = listOf(Opt(CommandFlag.ALL.option, null, "also the phone's and Receptor's health, for working out a problem"))

    override suspend fun run(call: Call): Int {
        call.emit(collect(call.caller, all = call.arguments(arguments)))
        return Exit.OK
    }

    private suspend fun collect(caller: Caller?, all: Boolean): JsonObject = buildJsonObject {
        val phone = readPhone(caller)
        put("access", if (phone.isPaused) "paused" else "on")
        val agent = caller?.let { findAgent(it.connectionId) }
        val settings = agent?.settings
        if (caller != null && isAgentPaused(caller.connectionId)) put(AgentStatus.PAUSED_KEY, true)
        if (caller != null && agent != null) {
            AgentStatus.listFields(agent).forEach { (key, value) -> put(key, value) }
            put("you", "${caller.clientName} (${ModeText.toTitle(agent.view)})")
            if (CameraAccess.forAgent(agent) == CameraAccess.ASK_SESSION) put("camera_approval", "once per session")
        }
        val rules = phone.rules
        val limited = rules.filterValues { it.hasRestrictions }
        val askingApps = limited.filterValues { it.canAct && !it.canActWithoutAsking }.keys.map(readLabel)
        put("asks", ModeText.toAsks(settings, phone.features, phone.owner, askingApps))
        val limits = limited.mapNotNull { (pkg, rule) ->
            val off = listOfNotNull("reading".takeUnless { rule.canRead }, "interaction".takeUnless { rule.canAct })
            if (off.isEmpty()) null else "${readLabel(pkg)} blocks ${off.joinToString(" and ")}"
        }
        val apps = if (phone.hasFullAccess) "every app, hidden ones included (${phone.owner} switched on Full access)"
        else if (settings?.canUseAnyApp == true) "any app that isn't hidden" else buildString {
            val allowed = rules.filter { it.value.allowed }.keys.map(readLabel)
            val refused = rules.filter { !it.value.allowed }.keys.map(readLabel)
            append(if (allowed.isEmpty()) "none allowed yet" else allowed.joinToString(", ") + " allowed")
            if (refused.isNotEmpty()) append("; ").append(refused.joinToString(", ")).append(" not allowed")
            append("; others ask once")
        }
        put("apps", (listOf(apps) + limits).joinToString("; "))
        phone.pins?.let { put("app_pins", it) }
        phone.screenUnlock?.let { put("screen_unlock", it) }
        put("abilities", phone.abilities)
        if (phone.offAbilities.isNotEmpty()) put("not_allowed", phone.offAbilities.joinToString("; "))
        put("photo_search", phone.photoSearch)
        if (all) readHealth().forEach { (key, value) -> put(key, value) }
        else put("more", "receptor status --all")
    }

    companion object {
        suspend fun collect(app: BrokerApp, caller: Caller? = null, all: Boolean = true): JsonObject =
            Status(app).collect(caller, all)

        private suspend fun readPhone(app: BrokerApp, caller: Caller?): Phone {
            val owner = app.prefs.ownerName
            val paused = app.access.isPaused()
            val facts = Abilities.getGrantFacts(app)
            val hidden = app.denyList.listHiddenPackages()
            val rules = app.prefs.apps().filterKeys { it !in hidden }
            val fullAccess = Risks.isOnForCallingAgent(Risks.Switch.FULL_ACCESS)
            val savedPins = app.savedPins.read()
            val pins = StatusPins.toLine(savedPins) { app.labels.readOrUsePackageName(it, Fallback.ANY_FAILURE) }
            val chosen = if (caller == null) Abilities.listChosen(app) else Abilities.listChosenForAgent(app, caller.connectionId)
            return Phone(paused, owner, app.features, rules, fullAccess, pins, readScreenUnlock(app, caller, LockScreenPin.from(savedPins)),
                listOffAbilities(app, caller), Abilities.toAgentLine(facts, chosen),
                app.sharedFiles.getPhotoSearchStatusLine())
        }

        private fun readScreenUnlock(app: BrokerApp, caller: Caller?, pin: LockScreenPin): String? {
            if (caller == null || !app.features.has(Feature.PIN_UNLOCK)) return null
            return UnlockWay.ofCallingAgent(app, caller.connectionId, pin).toStatusLine(app.prefs.ownerName)
        }

        private fun listOffAbilities(app: BrokerApp, caller: Caller?): List<String> =
            if (caller == null) emptyList()
            else Risks.listOffered(app).filter { it.ability.isShownInStatus && !Risks.isOnForCallingAgent(it) }.map { it.title }

        private fun readHealth(app: BrokerApp): JsonObject = buildJsonObject {
            val battery = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let {
                BatteryInput.parse(it.getIntExtra(BatteryManager.EXTRA_LEVEL, BatteryInput.DEFAULT_LEVEL),
                    it.getIntExtra(BatteryManager.EXTRA_SCALE, BatteryInput.DEFAULT_SCALE)) { it.getIntExtra(BatteryManager.EXTRA_PLUGGED, BatteryInput.DEFAULT_PLUGGED) }
            } ?: BatteryInput.Missing
            put("battery", battery.description)
            put("power_saver", app.getSystemService(PowerManager::class.java).isPowerSaveMode)
            put("child_processes", childProcessSetting(app))

            put("broker.version", BuildInfo.findInstalled(app, app.packageName)?.version ?: "?")
            put("broker.up", ago(app.startedAt))
            put("broker.battery", batteryMode(app, app.packageName))
            put("broker.standby_bucket", bucket(app))
            put("broker.last_exit", lastExit(app))
            put("broker.full_screen_approvals", app.getSystemService(NotificationManager::class.java).canUseFullScreenIntent())

            val hb = app.runtimeHeartbeat
            if (hb == null) {
                put("runtime", "no report yet")
            } else {
                put("runtime.last_report", Times.toShortText(app.shellHeartbeats.findReportAgoMs() ?: 0L) + " ago")
                hb.listStatusDiagnostics().forEach { field ->
                    val atMs = field.trafficAtMs
                    if (atMs != null) put("runtime.${field.key}", ago(atMs) + " ago") else put("runtime.${field.key}", field.value)
                }
            }
        }

        fun batteryMode(app: BrokerApp, pkg: String) =
            if (batteryFree(app, pkg)) "unrestricted"
            else "optimised (set to Unrestricted in App info > Battery)"

        fun bucket(context: Context): String {
            val raw = context.getSystemService(UsageStatsManager::class.java).appStandbyBucket
            return toStandbyBucket(raw).let { if (it == StandbyBucket.EXEMPT) "${it.label} ($raw)" else it.label }
        }

        fun standbyBucket(context: Context): StandbyBucket = toStandbyBucket(context.getSystemService(UsageStatsManager::class.java).appStandbyBucket)

        private fun toStandbyBucket(raw: Int): StandbyBucket = when (raw) {
            UsageStatsManager.STANDBY_BUCKET_ACTIVE -> StandbyBucket.ACTIVE
            UsageStatsManager.STANDBY_BUCKET_WORKING_SET -> StandbyBucket.WORKING_SET
            UsageStatsManager.STANDBY_BUCKET_FREQUENT -> StandbyBucket.FREQUENT
            UsageStatsManager.STANDBY_BUCKET_RARE -> StandbyBucket.RARE
            UsageStatsManager.STANDBY_BUCKET_RESTRICTED -> StandbyBucket.RESTRICTED
            else -> StandbyBucket.EXEMPT
        }

        fun lastExit(context: Context): String {
            val last = ProcessExits.findLast(context) ?: return "none recorded"
            return "${ProcessExits.toAgentText(last)}, ${ago(last.atMs)} ago" + (last.description?.let { " ($it)" } ?: "")
        }

        fun childProcessSetting(context: Context): String = when (childProcessLimit(context)) {
            ChildProcessLimit.OFF -> "unrestricted"
            ChildProcessLimit.LIMITED -> "restricted to ${ChildProcessLimit.MAX_PROCESSES} (turn on Developer options > Disable child process restrictions)"
            ChildProcessLimit.UNKNOWN -> "unknown"
        }

        fun childProcessLimit(context: Context): ChildProcessLimit = try {
            when (Settings.Global.getString(context.contentResolver, "settings_enable_monitor_phantom_procs")) {
                "false" -> ChildProcessLimit.OFF
                null, "true" -> ChildProcessLimit.LIMITED
                else -> ChildProcessLimit.UNKNOWN
            }
        } catch (e: SecurityException) {
            BrokerLog.recordEvent("Child process setting lookup unavailable")
            ChildProcessLimit.UNKNOWN
        }

        fun ago(t: Long): String = Times.toShortText(System.currentTimeMillis() - t)
    }
}
