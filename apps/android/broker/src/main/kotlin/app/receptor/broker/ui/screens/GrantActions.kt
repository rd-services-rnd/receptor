package app.receptor.broker.ui.screens

import app.receptor.broker.apps.appInfoIntent
import app.receptor.broker.apps.openIntentOrAppInfo
import app.receptor.broker.apps.toPackageUri
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.health.connect.client.HealthConnectClient
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.NotifListener
import app.receptor.broker.R
import app.receptor.broker.ui.activity
import app.receptor.broker.ui.openAppInfo
import app.receptor.broker.ui.openNotificationSettings
import receptor.core.abilities.AskablePermissions
import receptor.core.abilities.GrantAction
import receptor.core.abilities.GrantKind
import receptor.core.abilities.GrantStep
import receptor.core.abilities.PermissionRefusals
import receptor.core.modules.ModuleInterface
import app.receptor.broker.ui.screens.abilities.rememberHealthChooser
import app.receptor.broker.ui.screens.setup.downloadShell

internal class GrantActions(
    private val app: BrokerApp,
    private val context: Context,
    private val chooseHealth: (Set<String>) -> Unit,
    private val launchPermissions: (List<String>) -> Unit,
    private val reviewSettings: (GrantStep, isDisclosed: Boolean) -> Unit,
    val wasTried: (GrantKind) -> Boolean,
    private val saveRequest: (GrantStep, isDisclosed: Boolean) -> Unit,
) {
    fun request(step: GrantStep, isDisclosed: Boolean = false, guide: (() -> Unit)? = null) {
        if (guide != null && step.kind.shouldGuide(wasTried(step.kind), app.installSource)) {
            guide()
            return
        }
        when (val action = toAction(step)) {
            GrantAction.NothingToAsk -> app.changed()
            is GrantAction.RequestPermissions -> saveRequest(step.copy(permissions = action.permissions), isDisclosed)
            else -> saveRequest(step, isDisclosed)
        }
    }

    fun isBlocked(step: GrantStep): Boolean =
        toAction(step).let { it == GrantAction.OpenAppInfo || it == GrantAction.OpenNotificationSettings }

    fun buttonLabel(step: GrantStep): Int =
        when {
            step.kind == GrantKind.TEXTS_PERMISSIONS -> R.string.abilities_open
            isBlocked(step) -> R.string.abilities_open_permissions
            else -> R.string.abilities_allow
        }

    fun findAccessApp(kind: GrantKind): AccessApp? =
        findAccessApp(kind, AccessApp(context.packageName, context.getString(R.string.common_receptor))) {
            app.modules.findEndpoint(ModuleInterface.Standard.SCREEN)?.pkg?.let {
                AccessApp(it.packageName, it.label)
            }
        }

    fun openHealthSettings() = openAccess(context, GrantKind.HEALTH_CONNECT)

    fun openTextsAppInfo() {
        app.texts.findPermissionPackage()?.let { openAppInfo(context, it) }
    }

    private fun openTextsAccessPage() {
        val pkg = app.texts.findPermissionPackage() ?: return app.changed()
        val page = app.modules.findProvider(ModuleInterface.Standard.TEXTS.version)?.let(app.modules::findSettingsActivity)
        val pages = listOfNotNull(page?.let { Intent(Intent.ACTION_MAIN).setClassName(pkg, it) }, appInfoIntent(context, pkg))
        openIntentOrAppInfo(context, pages.first(), *pages.drop(1).toTypedArray())
    }

    fun requestNotifications(isDisclosed: Boolean = false) {
        val step = GrantStep(GrantKind.RUNTIME_PERMISSIONS, listOf(AskablePermissions.POST_NOTIFICATIONS))
        if (toAction(step) == GrantAction.NothingToAsk) reviewSettings(step, isDisclosed) else request(step, isDisclosed)
    }

    fun canGuideAgain(kind: GrantKind): Boolean = kind.shouldGuide(wasTried = true, app.installSource)

    fun requestRestrictedSettings(kind: GrantKind, isDisclosed: Boolean = false) {
        require(kind.canBeRestricted)
        reviewSettings(GrantStep(kind), isDisclosed)
    }

    fun checkShell() {
        if (!app.shell.report()) Toast.makeText(context, context.getString(R.string.grants_check_paused), Toast.LENGTH_LONG).show()
    }

    fun run(step: GrantStep) {
        when (val action = toAction(step)) {
            is GrantAction.RequestPermissions -> launchPermissions(action.permissions)
            GrantAction.OpenAppInfo, GrantAction.OpenNotificationSettings -> openBlockedSettings(context, action)
            GrantAction.NothingToAsk -> app.changed()
            GrantAction.ChooseHealthData -> chooseHealth(step.permissions.toSet())
            GrantAction.OpenTextsPermissions -> openTextsAccessPage()
            GrantAction.InstallShell -> downloadShell(context)
            is GrantAction.AskShellForPermissions -> openIntentOrAppInfo(context, app.shell.ask(action.permissions.toTypedArray()))
            GrantAction.AskShellForAllFiles -> openAccess(context, GrantKind.SHELL_ALL_FILES)
            is GrantAction.OpenAccessPage -> openAccess(context, action.kind)
        }
    }

    private fun toAction(step: GrantStep): GrantAction {
        val held = if (step.kind == GrantKind.TEXTS_PERMISSIONS) app.texts.listHeldPermissions()
        else step.permissions.filter(::isHeld).toSet()
        return GrantAction.build(step.kind, step.permissions, held, app.grantRefusals.blocked)
    }

    private fun isHeld(permission: String): Boolean = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}

private val GrantRequestSaver = listSaver<GrantStep?, String>(
    save = { step -> step?.let { listOf(it.kind.name) + it.permissions }.orEmpty() },
    restore = { saved -> GrantKind.find(saved.firstOrNull())?.let { GrantStep(it, saved.drop(1)) } },
)

@Composable
internal fun rememberGrantActions(app: BrokerApp, onLaunch: (GrantStep) -> Unit = {}): GrantActions {
    val context = LocalContext.current
    val activity = context.activity()
    var request by rememberSaveable(stateSaver = GrantRequestSaver) { mutableStateOf<GrantStep?>(null) }
    var pending by rememberSaveable(stateSaver = GrantRequestSaver) { mutableStateOf<GrantStep?>(null) }
    var askedWithRationale by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val chooseHealth = rememberHealthChooser(app)
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val refused = result.filterValues { !it }.keys
        if (activity != null) {
            val rationaleAfter = refused.filter(activity::shouldShowRequestPermissionRationale).toSet()
            val refusal = PermissionRefusals.build(refused, askedWithRationale.toSet(), rationaleAfter)
            app.grantRefusals.record(refusal, result.filterValues { it }.keys)
            if (refusal.isSilent) openBlockedSettings(context, GrantAction.forBlockedPermissions(refused))
        }
        app.changed()
    }
    val launch = { askable: List<String> ->
        askedWithRationale = ArrayList(askable.filter { activity?.shouldShowRequestPermissionRationale(it) == true })
        permissions.launch(askable.toTypedArray())
    }
    var settingsOnly by rememberSaveable { mutableStateOf(false) }
    var tried by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val actions = GrantActions(app, context, chooseHealth, launch, reviewSettings = { step, isDisclosed ->
        settingsOnly = true
        if (isDisclosed) request = step else pending = step
    }, wasTried = { it.name in tried }) { step, isDisclosed ->
        settingsOnly = false
        if (isDisclosed || step.kind == GrantKind.INSTALL_SHELL) request = step else pending = step
    }
    pending?.let { step ->
        GrantDisclosure(app, step, onContinue = { request = step }, onDismiss = { pending = null })
    }
    LaunchedEffect(request) {
        val step = request ?: return@LaunchedEffect
        request = null
        BrokerLog.catchAndRecordFailure("Grant step launch failed") {
            onLaunch(step)
            tried = ArrayList(tried + step.kind.name)
            when {
                !settingsOnly -> actions.run(step)
                step.kind.canBeRestricted -> actions.findAccessApp(step.kind)?.let { openAppInfo(context, it.packageName) }
                else -> openNotificationSettings(context)
            }
        }
    }
    return actions
}

@Composable
internal fun AskShellToReportWhileChecking(app: BrokerApp, isChecking: Boolean, resumed: Int) {
    LaunchedEffect(isChecking, resumed) { if (isChecking) app.shell.report() }
}

private fun accessPage(context: Context, kind: GrantKind): List<Intent> {
    val settingsUri = toPackageUri(context.packageName)
    return when (kind) {
        GrantKind.NOTIFICATION_ACCESS -> listOf(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(context, NotifListener::class.java).flattenToString()),
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
        )
        GrantKind.ACCESSIBILITY -> listAccessibilityActions().map(::Intent)
        GrantKind.USAGE_ACCESS -> listOf(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, settingsUri), Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        GrantKind.HEALTH_CONNECT -> listOf(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
        GrantKind.TEXTS_PERMISSIONS -> error("Use the active Texts module's App info")
        GrantKind.SHELL_ALL_FILES -> listOf(
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, toPackageUri(BrokerApp.FRONT_SHELL_PACKAGE)),
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
            appInfoIntent(context, BrokerApp.FRONT_SHELL_PACKAGE),
        )
        GrantKind.RUNTIME_PERMISSIONS, GrantKind.BACKGROUND_LOCATION, GrantKind.INSTALL_SHELL, GrantKind.SHELL_PERMISSIONS ->
            listOf(appInfoIntent(context))
    }
}

internal fun openAccess(context: Context, kind: GrantKind) {
    val pages = accessPage(context, kind)
    openIntentOrAppInfo(context, pages.first(), *pages.drop(1).toTypedArray())
}

internal fun listAccessibilityActions(): List<String> = listOf(Settings.ACTION_ACCESSIBILITY_SETTINGS)

private fun openBlockedSettings(context: Context, action: GrantAction) {
    if (action == GrantAction.OpenNotificationSettings) openNotificationSettings(context) else openAppInfo(context)
}
