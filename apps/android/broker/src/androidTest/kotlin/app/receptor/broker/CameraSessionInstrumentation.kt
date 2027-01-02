package app.receptor.broker

import android.Manifest
import android.app.Instrumentation
import android.os.Bundle
import app.receptor.broker.approval.openRequest
import app.receptor.broker.commands.BrokerCommands
import app.receptor.broker.commands.recordCommand
import app.receptor.broker.activity.ActivityFeed
import app.receptor.broker.commands.InProcessIo
import app.receptor.broker.connection.SessionPhotos
import app.receptor.broker.risk.Risks
import app.receptor.broker.storage.SqlOAuthStore
import app.receptor.uikit.check.DeviceCheckRun
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import receptor.core.Exit
import receptor.core.abilities.AbilityId
import receptor.core.auth.Connection
import receptor.core.auth.TokenRecord
import receptor.core.cli.Caller
import receptor.core.files.FrontHome
import receptor.core.mcp.ViewInput
import receptor.core.mcp.jsonObjectOf
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.Answer
import receptor.core.policy.Policy
import receptor.core.policy.RiskyAbilityId
import receptor.core.policy.Settings
import receptor.core.wire.ExecMode
import receptor.shell.FrontHomes
import java.io.ByteArrayOutputStream
import java.io.File

class CameraSessionInstrumentation : Instrumentation() {
    private val run = DeviceCheckRun(this)
    private val driver = ReceptorDriver(this)
    private val app by lazy { targetContext.applicationContext as BrokerApp }
    private val store by lazy { SqlOAuthStore(app.db, app.sandboxes) }
    private val agent = "camera-test"
    private val connection = Connection(agent, agent, "Example", "https://example.com", agent, 1, 1)
    private val caller = Caller(agent, connection.name, agent)
    private var questions = 0
    private var fingerprint = false
    private var longRun = false
    private var lockScreen = false
    private val gate by lazy {
        Policy({ request ->
            check(request.startsCamera && request.description?.title == "Use your camera")
            questions++
            Answer.APPROVED
        }, app.sessions, object : Settings {
            override fun findAgent(connectionId: String) = app.prefs.findAgent(connectionId)?.settings
            override fun isAgentPaused(connectionId: String) = app.agentPauses.isPaused(connectionId)
        }, app.clock)
    }
    private val commands by lazy { BrokerCommands.registry(app, gate = gate) }
    private val folders by lazy { FrontHomes(app.filesDir).getFolders(FrontHome.parse(agent)) }

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        fingerprint = arguments?.getString("fingerprint") == "true"
        lockScreen = arguments?.getString("lockScreen") == "true"
        longRun = arguments?.getString("longRun") == "true"
        start()
    }

    override fun onStart() {
        waitForIdleSync()
        uiAutomation.grantRuntimePermission(targetContext.packageName, Manifest.permission.CAMERA)
        app.prefs.acceptTerms()
        app.prefs.setupDone = true
        app.access.markOpened()
        app.access.resume()
        seed()
        val monitor = addMonitor(CaptureActivity::class.java.name, null, false)
        val main = driver.launch()
        driver.waitUntil("main page not in front") { app.isForeground }
        if (lockScreen) {
            ending("lock") {
                uiAutomation.executeShellCommand("input keyevent KEYCODE_SLEEP").use {
                    android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
                }
                driver.waitUntil("screen did not turn off") { !app.getSystemService(android.os.PowerManager::class.java).isInteractive }
            }
            removeMonitor(monitor)
            return run.finish()
        }
        if (longRun) {
            run.check("camera stays awake and closes after five minutes") {
                runBlocking { photo("back") }
                driver.waitForText("1 photo taken")
                val started = android.os.SystemClock.elapsedRealtime()
                val activity = monitor.lastActivity
                check(activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0)
                driver.waitUntil("idle camera stayed open", 310_000L) { activity.isDestroyed && app.camera.sessions.active() == null }
                check(android.os.SystemClock.elapsedRealtime() - started in 295_000L..310_000L)
                check(activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON == 0)
            }
            removeMonitor(monitor)
            return run.finish()
        }
        if (fingerprint) driver.leave()
        run.check("one answer covers both lenses and only the original photos") {
            runBlocking {
                val first = async(Dispatchers.IO) { photo("back") }
                if (fingerprint) {
                    driver.waitUntil("camera question missing") { app.approvals.pending().any { it.startsCamera } }
                    val request = app.approvals.pending().single { it.startsCamera }
                    runOnMainSync { openRequest(main, request.id) }
                    driver.waitForText("Example wants to use your camera")
                    driver.waitForText("It can take photos with either camera until you tap Done.")
                    driver.tap(targetContext.getString(R.string.approval_approve_with_fingerprint))
                }
                waitForCountdown()
                val path = first.await()
                driver.waitForText("1 photo taken")
                check(photo("front") != path)
                driver.waitForText("2 photos taken")
                if (fingerprint) {
                    val rows = ActivityFeed(app).lines().filter { it.command == "receptor cam photo" }
                    check(rows.count { it.kind == ActivityFeed.Kind.ASKED } == 1)
                    check(rows.count { it.kind == ActivityFeed.Kind.LEFT } == 2)
                } else check(questions == 1)
                val viewer = SessionPhotos(app)
                val input = ViewInput.parse(jsonObjectOf("path" to path)) {}
                fun view() = viewer.view(connection.principal(ExecMode.RECEPTOR), File(path), input)
                check(requireNotNull(view()).bytes.isNotEmpty())
                File(path).writeBytes(ByteArray(File(path).length().toInt()))
                check(view() == null)
                driver.tap("Done")
                waitForEnd()
            }
        }
        if (fingerprint) return run.finish()
        ending("Done") { driver.tap("Done") }
        ending("agent pause") { app.agentPauses.pause(agent) }
        ending("phone pause") { app.pause("a request") }
        ending("agent camera switch") { app.prefs.setAgentAbility(agent, AbilityId.CAMERA, false) }
        ending("phone camera switch") { app.prefs.setAbility(AbilityId.CAMERA, false) }
        ending("risky switch") { Risks.turnOffForOwner(app, RiskyAbilityId.CAMERA) }
        ending("read only") { app.prefs.saveAgent(agent, AgentRecord.build(AgentMode.READ_ONLY)) }
        ending("sign out") { app.agentPauses.endForSignOut(connection) }
        ending("disconnect") { store.deleteConnection(agent) }
        ending("another approval") {
            runBlocking {
                val waiting = async(Dispatchers.IO) { app.policy.admitView(caller, "other.jpg") }
                driver.waitUntil("no view question") { app.approvals.anyWaiting() }
                check(app.camera.sessions.active() == null)
                app.approvals.denyAll()
                waiting.await()
            }
        }
        ending("lost focus") { runOnMainSync { monitor.lastActivity.onWindowFocusChanged(false) } }
        ending("hidden preview") { runOnMainSync { monitor.lastActivity.window.decorView.visibility = android.view.View.INVISIBLE } }
        ending("interrupted camera") {
            runOnMainSync {
                val preview = requireNotNull(findPreview(monitor.lastActivity.window.decorView))
                preview.controller = null
            }
        }
        ending("leaving") { driver.leave() }
        removeMonitor(monitor)
        run.finish()
    }

    private fun findPreview(view: android.view.View): androidx.camera.view.PreviewView? {
        if (view is androidx.camera.view.PreviewView) return view
        if (view !is android.view.ViewGroup) return null
        return (0 until view.childCount).firstNotNullOfOrNull { findPreview(view.getChildAt(it)) }
    }

    private fun seed() {
        store.putConnection(connection)
        store.putToken(TokenRecord("camera-refresh", TokenRecord.Kind.REFRESH, agent, resource = "", expiresAt = Long.MAX_VALUE))
        app.agentPauses.resumeFromOwner(agent)
        if (app.access.isPaused()) app.resume()
        check(app.prefs.saveAgent(agent, AgentRecord.build(AgentMode.ASK_ME_FIRST)))
        app.prefs.setAbility(AbilityId.CAMERA, true)
        app.prefs.setAgentAbility(agent, AbilityId.CAMERA, true)
        Risks.turnOnAfterOwnerFingerprint(app, RiskyAbilityId.CAMERA)
        app.changed()
    }

    private fun ending(name: String, end: () -> Unit) = run.check(name) {
        app.camera.end()
        seed()
        driver.waitUntil("not back on the main page") { app.isForeground }
        runBlocking {
            val shot = async(Dispatchers.IO) { photo("back", cancelled = true) }
            waitForCountdown()
            end()
            app.changed()
            waitForEnd()
            shot.await()
        }
    }

    private fun waitForCountdown() {
        driver.waitUntil("no spoken countdown", 20_000L) {
            driver.findRoot()?.let { hasCountdown(it) } == true
        }
        driver.waitForText("Example is using your camera")
        driver.waitForText("Done")
    }

    private fun hasCountdown(node: android.view.accessibility.AccessibilityNodeInfo): Boolean =
        node.contentDescription?.toString() == "Taking a photo in 3…" ||
            (0 until node.childCount).any { node.getChild(it)?.let(::hasCountdown) == true }

    private fun waitForEnd() = driver.waitUntil("camera still open") { app.camera.sessions.active() == null }

    private suspend fun photo(lens: String, cancelled: Boolean = false): String {
        val output = ByteArrayOutputStream()
        val io = InProcessIo(output, null, folders, app.clock, BrokerLog::recordFailure)
        val registry = if (fingerprint) app.commands else commands
        val result = registry.dispatch(listOf("cam", "photo", "--lens", lens), caller, io) { call, code, failure -> app.recordCommand(call, code, failure) }
        check((result != Exit.OK) == cancelled) { "Unexpected photo result: $result $output" }
        return output.toString().trim()
    }
}
