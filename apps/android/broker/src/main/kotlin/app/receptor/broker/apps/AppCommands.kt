package app.receptor.broker.apps

import app.receptor.broker.BrokerApp
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.commands.Describe
import app.receptor.broker.pin.Unlock
import app.receptor.broker.pin.buildLockedFailure
import receptor.core.cli.Reason
import android.app.ActivityManager
import receptor.core.abilities.AbilityId
import receptor.core.abilities.PermissionRequestText
import receptor.core.apps.SystemPackages
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Exit
import receptor.core.cli.AppInput
import receptor.core.cli.AppIntentInput
import receptor.core.cli.ArgumentParser
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandFailure
import receptor.core.cli.Opt
import receptor.core.cli.Tier
import receptor.core.features.Feature

internal fun requireLaunchTarget(target: String?): String = target ?: throw receptor.core.cli.Reasons.fail(
    Reason.UNAVAILABLE, "Android couldn't choose an app to open.", "Specify the app with --package <package>.",
)

private fun requireLaunchReady(app: BrokerApp) {
    if (!app.screen.isEnabled()) {
        throw receptor.core.cli.Reasons.fail(Reason.ABILITY_OFF, "Opening apps needs Receptor's screen access, which Android has turned off.", PermissionRequestText.toAskHint(AbilityId.SCREEN))
    }
}

private suspend fun startApprovedActivity(app: BrokerApp, call: Call, intent: Intent, target: String) {
    requireLaunchReady(app)
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        val expected = if (intent.action == Intent.ACTION_CHOOSER) {
            intent.resolveActivity(app.packageManager)?.packageName ?: SystemPackages.INTENT_RESOLVER
        } else target
        ApprovedActivity.open(app.isForeground, target, { app.startActivity(intent) }, app.screen::front, expected,
            findLockedFailure = { if (Unlock.isLocked(app)) buildLockedFailure(app, call) else null }) { op, args ->
            ApprovedActivity.send(app, intent, op, args)
        }
    } catch (e: ActivityNotFoundException) {
        throw CommandFailure(Exit.FAILED, "nothing on the phone handles that")
    } catch (e: SecurityException) {
        throw CommandFailure(Exit.DENIED, e.message ?: "not allowed")
    }
}

class AppList(private val app: BrokerApp) : Command() {
    override val name = "app list"
    override val summary = "Apps you can open"
    override val tier = Tier.METADATA
    override val listing = true

    override suspend fun run(call: Call): Int {
        val apps = listLauncherAppLabels(app)
        call.emitList(apps.map { (pkg, label) -> buildJsonObject { put("app", label); put("package", pkg) } })
        return Exit.OK
    }
}

class AppLaunch internal constructor(
    private val description: (Call) -> receptor.core.cli.Description?,
    private val launch: suspend (Call, String) -> Unit,
) : Command() {
    constructor(app: BrokerApp) : this({ Describe.app(app, it) }, { call, pkg ->
        val intent = app.packageManager.getLaunchIntentForPackage(pkg) ?: throw CommandFailure(Exit.FAILED, "$pkg can't be opened")
        requireLaunchReady(app)
        AppGate.admit(app, call, pkg)
        startApprovedActivity(app, call, intent, pkg)
    })

    override val feature = Feature.SCREEN_CONTROL
    override val arguments = ArgumentParser(AppInput::parseLaunch)
    override fun describe(call: Call) = description(call)
    override val name = "app launch"
    override val usage = "<package>"
    override val summary = "Open an app"
    override val tier = Tier.ACT

    override suspend fun run(call: Call): Int {
        launch(call, call.arguments(arguments).name.getOrThrow())
        return Exit.OK
    }
}

class AppOpen(private val app: BrokerApp) : Command() {
    override val feature = Feature.SCREEN_CONTROL
    override val arguments = ArgumentParser(AppInput::parseOpen)
    override fun describe(call: Call) = Describe.app(app, call)
    override val name = "app open"
    override val usage = "<uri>"
    override val summary = "Open a link or deep link (https:, geo:, tel: shows the dialler only)"
    override val tier = Tier.ACT
    override val options = listOf(Opt("package", "PACKAGE", "open it in this app"))

    override suspend fun run(call: Call): Int {
        val input = call.arguments(arguments)
        val uri = Uri.parse(input.uri.getOrThrow())
        val intent = Intent(Intent.ACTION_VIEW, uri).apply { input.packageName?.let(::setPackage) }
        AppGate.checkIntent(app, intent)
        requireLaunchReady(app)
        val target = requireLaunchTarget(AppGate.target(app, intent))
        AppGate.admit(app, call, target)
        startApprovedActivity(app, call, intent.setPackage(target), target)
        return Exit.OK
    }
}

class AppIntent(private val app: BrokerApp) : Command() {
    override val feature = Feature.SCREEN_CONTROL
    override val arguments = ArgumentParser(AppIntentInput::parse)
    override fun describe(call: Call) = Describe.app(app, call)
    override val name = "app intent"
    override val summary = "Start any activity intent (action, data, extras, package)"
    override val tier = Tier.ACT
    override val options = listOf(
        Opt("action", "ACTION", "e.g. android.intent.action.SEND"),
        Opt("data", "URI", "data URI"),
        Opt("type", "MIME", "MIME type"),
        Opt("package", "PACKAGE", "target app"),
        Opt("component", "PKG/CLASS", "exact activity"),
        Opt("category", "CATEGORY", "add a category (repeatable)"),
        Opt("extra", "KEY=VALUE", "a string extra (repeatable)"),
        Opt("chooser", null, "show the share sheet instead of picking an app"),
    )

    override suspend fun run(call: Call): Int {
        val input = call.arguments(arguments)
        var intent = buildActivityIntent(input)
        AppGate.checkIntent(app, intent)
        requireLaunchReady(app)
        val target = AppGate.target(app, intent)
        if (input.isChooser && target == null) AppGate.awaitNoRequests(app, call.caller.connectionId)
        else AppGate.admit(app, call, requireLaunchTarget(target))
        if (input.isChooser) intent = Intent.createChooser(intent, null)
        else intent.setPackage(checkNotNull(target))
        startApprovedActivity(app, call, intent, target ?: SystemPackages.ANDROID)
        return Exit.OK
    }
}

class AppStop(private val app: BrokerApp) : Command() {
    override val feature = Feature.SCREEN_CONTROL
    override val arguments = ArgumentParser(AppInput::parseStop)
    override fun describe(call: Call) = Describe.app(app, call)
    override val name = "app stop"
    override val usage = "<package>"
    override val summary = "Stop an app's background processes (Android doesn't allow more)"
    override val tier = Tier.ACT

    override suspend fun run(call: Call): Int {
        val pkg = call.arguments(arguments).name.getOrThrow()
        app.getSystemService(ActivityManager::class.java).killBackgroundProcesses(pkg)
        call.out("asked Android to stop $pkg's background processes")
        return Exit.OK
    }
}
