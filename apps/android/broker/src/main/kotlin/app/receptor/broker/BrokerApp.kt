package app.receptor.broker

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.GrantRefusals
import app.receptor.broker.abilities.OwnerPermissionRequests
import app.receptor.broker.activity.ActivityFeed
import app.receptor.broker.activity.items.ActivityItemOpener
import app.receptor.broker.activity.items.ActivityReferences
import app.receptor.broker.activity.CallSteps
import app.receptor.broker.agents.Access
import app.receptor.broker.agents.AgentPauses
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.agents.PeerLookup
import app.receptor.broker.approval.AllowList
import app.receptor.broker.approval.Approvals
import app.receptor.broker.approval.ForegroundPromptQueue
import app.receptor.broker.apps.buildAppLabels
import app.receptor.broker.commands.BrokerCommands
import app.receptor.broker.commands.CommandAdmission
import app.receptor.broker.commands.Help
import app.receptor.broker.connection.watchConnectionHistory
import app.receptor.broker.connection.createHistoryStore
import app.receptor.broker.connection.ShellChange
import app.receptor.broker.connection.ShellControl
import app.receptor.broker.connection.PairingWindows
import app.receptor.broker.events.Events
import app.receptor.broker.events.Triggers
import app.receptor.broker.health.HealthStore
import app.receptor.broker.notify.BrokerNotifications
import app.receptor.broker.notify.Notices
import app.receptor.broker.phone.BuildInfo
import app.receptor.broker.phone.CameraRequests
import app.receptor.broker.phone.FeedUpdates
import app.receptor.broker.phone.PlacesAccess
import app.receptor.broker.phone.TextsAccess
import app.receptor.broker.pin.LockPinDeletion
import app.receptor.broker.pin.SavedPins
import app.receptor.broker.remote.HeldLinks
import app.receptor.broker.remote.Links
import app.receptor.broker.remote.RelaySelection
import app.receptor.broker.risk.DenyList
import app.receptor.broker.risk.Risks
import app.receptor.broker.sandbox.CodeEgress
import app.receptor.broker.sandbox.CodeSandboxes
import app.receptor.broker.sandbox.SandboxAssignmentStore
import app.receptor.broker.sandbox.SandboxHomeMoves
import app.receptor.broker.sandbox.SandboxPreparation
import app.receptor.broker.sandbox.SandboxRemovals
import app.receptor.broker.sandbox.SandboxSetups
import app.receptor.broker.sandbox.SandboxUsages
import app.receptor.broker.sandbox.buildSandboxAssignments
import app.receptor.broker.screen.ActingPill
import app.receptor.broker.screen.ScreenAccess
import app.receptor.broker.screen.ScreenPinEntry
import app.receptor.broker.storage.AuditedWrites
import app.receptor.broker.storage.Db
import app.receptor.broker.storage.Prefs
import app.receptor.broker.storage.SqlOAuthStore
import app.receptor.broker.problems.OwnerProblems
import app.receptor.broker.shared.SharedFilesAccess
import app.receptor.broker.notify.clearOwnerRequests
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.wire.Wire
import receptor.core.files.AppFolders
import receptor.core.prefs.StoredKey.Fixed
import android.app.Application
import android.content.Context
import android.os.Process
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import app.receptor.androidkit.PackageDataDirs
import app.receptor.broker.connection.BrokerConnectionHost
import app.receptor.broker.sandbox.stopSandboxesPausedBeforeStart
import app.receptor.broker.sandbox.stopShellAndSandboxesWhilePaused
import receptor.core.audit.AuditLog
import receptor.core.auth.AuthServer
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Description
import receptor.core.policy.Policy
import receptor.core.policy.RiskyAbilityId
import receptor.core.policy.Sessions
import receptor.core.policy.Settings
import receptor.core.cli.Call
import receptor.core.cli.CommandFailure
import receptor.core.cli.Outbound
import receptor.core.features.Features
import app.receptor.broker.modules.AndroidModulePackages
import app.receptor.broker.modules.AndroidModuleConnector
import app.receptor.broker.modules.DbModuleStore
import app.receptor.broker.modules.InstalledModules
import app.receptor.broker.modules.ModuleClient
import app.receptor.broker.modules.ModulePackageEvents
import app.receptor.broker.modules.onInstalledModulesChanged
import receptor.core.update.InstallSource
import receptor.core.wire.Peer
import receptor.core.wire.PeerApp
import receptor.core.wire.PeerInstance
import receptor.core.wire.RuntimeInstance

private const val UNASKED_BURST_MORE_THAN = 5
private const val UNASKED_BURST_WINDOW_MS = 5 * 60_000L

class BrokerApp : Application() {
    internal lateinit var modules: InstalledModules
        private set
    internal lateinit var moduleClient: ModuleClient
        private set

    val features: Features get() = if (::modules.isInitialized) modules.features else Features.BASE
    val installSource: InstallSource by lazy { InstallSource.of(packageManager.getInstallSourceInfo(packageName).installingPackageName) }
    private val random = java.security.SecureRandom()
    val clock = receptor.core.Clock(System::currentTimeMillis)
    val fillRandomBytes: (ByteArray) -> Unit = random::nextBytes
    val ids = receptor.core.Ids(fillRandomBytes, random::nextInt)
    internal val addressCheckKey = ids.token()
    val callGrants = receptor.core.auth.CallGrants(clock, ids)
    val agentPauses = AgentPauses(this)
    val accessCheckIns = app.receptor.broker.agents.AccessCheckIns(this)
    internal val camera by lazy { CameraRequests(this) }
    val heldLinks by lazy { HeldLinks(this) }
    val peers by lazy { PeerLookup(this) }
    val localFront: PeerInstance by lazy { PeerInstance(Peer(PeerApp.Front, Process.myUid()), RuntimeInstance.create(ids)) }
    val commandAdmission by lazy { CommandAdmission(this) }
    val appFolders by lazy { AppFolders(PackageDataDirs(this)) }
    val connectionHost by lazy { BrokerConnectionHost(this) }

    internal fun findAgent(connectionId: String) = OwnerPermissions.findAgent(this, connectionId)

    internal fun isRuntimeInstalledWithReceptorKey(): Boolean =
        BuildInfo.findInstalled(this, FRONT_SHELL_PACKAGE) != null &&
            packageManager.checkSignatures(packageName, FRONT_SHELL_PACKAGE) == android.content.pm.PackageManager.SIGNATURE_MATCH

    internal val connectionHistory by lazy { createHistoryStore(this) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val pinTyping = receptor.core.screen.PinTypingHold()
    val typedPinMask by lazy { receptor.core.modules.screen.ScreenPinMask(packageName) }
    internal val lockPinDeletion by lazy { LockPinDeletion(scope, moduleClient, BrokerLog::recordFailure) }
    internal val screenPinEntry by lazy { ScreenPinEntry(moduleClient, pinTyping, typedPinMask) }
    internal val savedPins by lazy { SavedPins(moduleClient, BrokerLog::recordFailure) }
    internal val screenSetup by lazy { app.receptor.broker.screen.ScreenSetupReader(moduleClient, BrokerLog::recordFailure) }
    internal val screen by lazy { ScreenAccess(this) }
    internal val actingPill by lazy { ActingPill(this) }

    lateinit var db: Db
        private set
    lateinit var access: Access
        private set
    lateinit var auditCheck: receptor.core.audit.AuditCheck
        private set
    val auditedWrites: AuditedWrites get() = db.auditedWrites
    val audit: AuditLog get() = db.audit
    lateinit var auth: AuthServer
        private set
    internal val pairingWindows = PairingWindows(clock)
    lateinit var approvals: Approvals
        private set
    lateinit var sessions: Sessions
        private set
    lateinit var commands: CommandRegistry
        private set
    lateinit var links: Links
        private set
    lateinit var denyList: DenyList
        private set
    lateinit var events: Events
        private set
    lateinit var triggers: Triggers
        private set
    lateinit var allowList: AllowList
        private set
    lateinit var prefs: Prefs
        private set
    lateinit var notices: Notices
        private set
    lateinit var shell: ShellControl
        private set
    lateinit var activity: ActivityFeed
        private set
    internal val activityReferences by lazy { ActivityReferences(db) }
    val relays by lazy { RelaySelection(this) }
    val relayChoice get() = relays.current
    val labels = buildAppLabels(this)
    val calls = CallSteps()
    private val unaskedTimes = mutableMapOf<Outbound, ArrayDeque<Long>>()
    val health by lazy { HealthStore(this) }
    val feedUpdates by lazy { FeedUpdates(this) }
    internal val problems by lazy { OwnerProblems(this) }
    internal val places by lazy { PlacesAccess(this) }
    internal val texts by lazy { TextsAccess(this) }
    internal val sharedFiles by lazy { SharedFilesAccess(this) }
    internal val permissionRequests by lazy { OwnerPermissionRequests(this) }
    val recentCodes = receptor.core.policy.RecentCodes(clock)

    internal val foregroundPrompts = ForegroundPromptQueue(clock)
    val grantRefusals = GrantRefusals()
    internal val connectedNotice = app.receptor.broker.notify.ConnectedNotice(this)
    val isForeground: Boolean get() = foregroundPrompts.isForeground

    fun onActivityResumed() {
        places.refresh()
        texts.refreshWatch()
        sandboxes.endAppInfoVisits()
        foregroundPrompts.onResumed()
        changed()
    }

    fun onActivityPaused() = foregroundPrompts.onPaused()

    val shellHeartbeats = receptor.core.wire.HeartbeatLog(clock)
    val runtimeHeartbeat: receptor.core.wire.RuntimeHeartbeat? get() = shellHeartbeats.lastReport

    val startedAt = System.currentTimeMillis()

    private val _changes = MutableStateFlow(0L)
    val changes: StateFlow<Long> = _changes

    internal val codeSandboxes by lazy { CodeSandboxes(this) }
    internal val codeEgress by lazy { CodeEgress(this) }
    internal val sandboxPreparation by lazy { SandboxPreparation(this) }
    val sandboxStore by lazy { SandboxAssignmentStore(db) }
    val sandboxes by lazy {
        buildSandboxAssignments(
            listConnectionIds = { auth.connections().map { it.id } },
            findStoredAgent = prefs::findStoredAgent,
            getFeatures = { features },
            store = sandboxStore,
            listInstalled = peers::listInstalledSandboxUids,
            isInstalledPeer = peers::isSandboxPeer,
            newId = { ids.token(24) },
            requestStop = { assignment, onResult ->
                callGrants.deleteBoundTo(assignment.peer)
                shell.sandbox.stopSandbox(assignment, onResult)
            },
            recordEvent = BrokerLog::recordEvent,
            onChanged = ::changed,
        )
    }

    val sandboxSetups by lazy {
        SandboxSetups(scope, sandboxes, SandboxSetups.Steps(sandboxHomeMoves::move), ::changed, BrokerLog::recordFailure)
    }
    val sandboxUsages by lazy { SandboxUsages(this) }
    private val sandboxHomeMoves by lazy {
        SandboxHomeMoves(scope, { from, to -> sandboxes.canMoveHome(from, to) }, codeSandboxes::moveHome, BrokerLog::recordFailure)
    }

    fun changed() { _changes.value = System.nanoTime() }

    override fun onCreate() {
        super.onCreate()
        BrokerNotifications.createChannels(this)
        db = Db(this, clock)
        access = Access(db, clock)
        prefs = Prefs(db, clock) { features }
        val modulePackages = AndroidModulePackages(this)
        modules = InstalledModules(
            modulePackages, DbModuleStore(db, auditedWrites),
            { actor, action, detail -> audit.record(actor, action, detail) },
            BrokerLog::recordFailure,
            { previous -> Risks.turnOffAfterModuleChange(this, RiskyAbilityId.UNLOCK_PIN, previous) },
            this::onInstalledModulesChanged,
            Dispatchers.IO.limitedParallelism(1),
        )
        moduleClient = ModuleClient(
            scope, modules::findEndpoint, { it.isCurrent(modulePackages) },
            AndroidModuleConnector(this, modulePackages), BrokerLog::recordFailure, history = connectionHistory.history,
        )
        auditCheck = receptor.core.audit.AuditCheck(audit::verify, clock) { db.save(Fixed.LOG_CHECK, it) }
        approvals = Approvals(this)
        sessions = Sessions(clock)
        SandboxRemovals.watch(this)
        links = Links(db, ids)
        denyList = DenyList(db)
        Risks.app = this
        receptor.core.policy.Redact.showCodes = { Risks.isOnForCallingAgent(Risks.Switch.READ_CODES) }
        triggers = Triggers(this)
        allowList = AllowList(this)
        events = Events(this)
        notices = Notices(this)
        shell = ShellControl(this)
        activity = ActivityFeed(this)
        BrokerLog.runOrLetRecorderHandleFailure("History monitor failed") { watchConnectionHistory() }
        scope.launch { sharedFiles.owner.releaseUnshared() }
        Watchdog.schedule(this)
        sharedFiles.syncBackgroundIndexing()
        scope.launch(Dispatchers.IO) {
            BrokerLog.catchAndRecordFailureRethrowingCancellation("Photo index startup cleanup failed") {
                sharedFiles.retryPendingPhotoDeletion()
            }
        }
        auth = AuthServer(
            store = SqlOAuthStore(db, sandboxes) { connectionId, deleted ->
                deleted?.let(agentPauses::endForDeletedConnection)
                deleted?.let(accessCheckIns::endForDeletedConnection)
                BrokerNotifications.clearOwnerRequests(this, connectionId)
                sharedFiles.onConnectionDeleted()
                shell.sandbox.deleteFrontHome(connectionId)
                ActivityItemOpener(this).deleteCopies()
                places.invalidate()
                triggers.scheduleAlarm()
                sandboxes.requestPendingStops()
            },
            clock = clock,
            ids = ids,
            recordInputFailure = { BrokerLog.recordFailure(it) },
            pairing = pairingWindows.everyDirectRoute,
            isThisPhonePairingOpen = pairingWindows.thisPhone::isOpen,
            history = connectionHistory.history,
            acceptsPublicIssuer = { pairingWindows.webAddress.isOpen() && prefs.findDirectOrigin()?.base == it },
            onPending = { pending -> scope.launch { approvals.signIn(pending) } },
            gate = { access.closedReason() },
            log = { action, detail, outcome -> BrokerLog.catchAndRecordFailure("OAuth audit recording failed") { audit.record("system", action, detail, outcome) } },
            findExecMode = { OwnerPermissions.getExecMode(this, it) },
        )
        val policySettings = object : Settings {
            override fun findAgent(connectionId: String) = OwnerPermissions.findAgent(this@BrokerApp, connectionId)?.settings
            override fun isAgentPaused(connectionId: String) = agentPauses.isPaused(connectionId)
            override fun ability(call: Call): CommandFailure? = Abilities.check(this@BrokerApp, call)
            override fun prepareUnaskedNotice(call: Call, kind: Outbound): () -> Unit {
                val description = BrokerLog.catchAndRecordFailure("Unasked action description failed") { call.command.describe(call) }.getOrNull()
                return { BrokerLog.catchAndRecordFailure("Unasked action notice failed") { showUnaskedNotice(call.caller.clientName, description, kind) } }
            }
            override val ownerName get() = prefs.ownerName
        }
        sessions.markStartedBeforeRestart(auth.connections().map { it.id })
        policy = Policy(approvals, sessions, policySettings, clock)
        commands = BrokerCommands.registry(this, gate = policy).also { r ->
            r.ownerName = { prefs.ownerName }
            r.intro = { caller -> Help.intro(this, caller) }
        }
        audit.record("system", AuditAction.BROKER_START, "version ${packageManager.getPackageInfo(packageName, 0).versionName}")
        sandboxes.trackPreparedIfNoneHeld()
        sandboxes.applyModes()
        stopSandboxesPausedBeforeStart()
        ModulePackageEvents.watch(this)
        screen.watchAndroidAccess()
        scope.launch { modules.rescan() }
    }

    private fun showUnaskedNotice(who: String, description: Description?, kind: Outbound) {
        val now = System.currentTimeMillis()
        val recent = synchronized(unaskedTimes) {
            val times = unaskedTimes.getOrPut(kind) { ArrayDeque() }
            times.addLast(now)
            while (now - times.first() > UNASKED_BURST_WINDOW_MS) times.removeFirst()
            times.size
        }
        if (recent > UNASKED_BURST_MORE_THAN) BrokerNotifications.burst(this, who, recent, kind)
        else BrokerNotifications.sentUnasked(this, who, description?.done,
            description?.fields?.firstOrNull { it.first == "Message" }?.second, kind.noun)
    }

    fun pause(from: String, action: AuditAction = AuditAction.ACCESS_PAUSE, shellChange: ShellChange = ShellChange.NOW) {
        if (access.isPaused()) return
        access.pause(from)
        places.invalidate()
        callGrants.deleteAll()
        links.revokeAll()
        approvals.denyAll()
        audit.record(AuditActor.OWNER, action, from)
        changeShell(shellChange) { stopShellAndSandboxesWhilePaused() }
        sessions.endAllJobs()
        changed()
        KillSwitchTile.refresh(this)
    }

    fun resume() {
        access.resume()
        agentPauses.cancelStopsOfAgentsNotPaused()
        places.refresh()
        audit.record(AuditActor.OWNER, AuditAction.ACCESS_RESUME, "")
        shell.start()
        changed()
        KillSwitchTile.refresh(this)
    }

    lateinit var policy: Policy
        private set

    fun onOwnerOpened() {
        if (!access.isPaused()) access.markOpened()
    }

    fun disconnectAll(action: AuditAction = AuditAction.DISCONNECT_ALL) {
        OwnerPermissions.disconnectAllAgents(auth.connections().map { it.id }, sandboxSetups::cancel) { id ->
            auth.revoke(id)
            sessions.forget(id)
        }
        links.revokeAll()
        audit.record(AuditActor.OWNER, action, "")
        changed()
    }

    fun disconnect(connectionId: String, action: AuditAction = AuditAction.REVOKE): Boolean =
        OwnerPermissions.disconnectAgent(connectionId, sandboxSetups::cancel) { revokeConnection(connectionId, action) }

    internal fun revokeConnection(connectionId: String, action: AuditAction): Boolean {
        val c = auth.connection(connectionId) ?: auth.connections().firstOrNull { it.id == connectionId } ?: return false
        auth.revoke(c.id)
        sessions.forget(c.id)
        audit.record(AuditActor.OWNER, action, "${c.name} (${c.id})")
        changed()
        return true
    }

    private fun changeShell(shellChange: ShellChange, change: () -> Unit) = when (shellChange) {
        ShellChange.NOW -> change()
        ShellChange.AFTER_REPLY -> {
            scope.launch {
                delay(ShellChange.AFTER_REPLY_DELAY_MS)
                change()
            }
            Unit
        }
    }

    companion object {
        const val FRONT_SHELL_PACKAGE = Wire.FRONT_SHELL_PACKAGE
        const val CONTROL_PERMISSION = "app.receptor.permission.CONTROL"

        fun of(context: Context) = context.applicationContext as BrokerApp
    }
}
