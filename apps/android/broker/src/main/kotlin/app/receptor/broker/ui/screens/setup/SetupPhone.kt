package app.receptor.broker.ui.screens.setup

import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens
import app.receptor.broker.apps.openIntentOrAppInfo
import app.receptor.broker.apps.toPackageUri
import android.app.NotificationManager
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon as AndroidIcon
import android.os.PowerManager
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.KillSwitchTile
import app.receptor.broker.R
import app.receptor.broker.ui.*
import receptor.core.prefs.SetupStep
import app.receptor.broker.ui.screens.SetupFlow
import app.receptor.broker.ui.screens.SetupPage
import app.receptor.broker.ui.screens.SetupPart
import app.receptor.broker.ui.screens.rememberGrantActions

internal enum class SetupReadiness(
    val step: SetupStep,
    @StringRes val title: Int,
    @StringRes val subtitle: Int,
    @StringRes val button: Int,
) {
    NOTIFICATIONS(SetupStep.NOTIFICATIONS, R.string.setup_notifications_title, R.string.setup_notifications_body, R.string.abilities_allow),
    LOCK_SCREEN(SetupStep.LOCK_SCREEN, R.string.setup_fullscreen_title, R.string.setup_fullscreen_body, R.string.abilities_open),
    BACKGROUND(SetupStep.BACKGROUND, R.string.setup_battery_title, R.string.setup_battery_body, R.string.abilities_allow),
    TILE(SetupStep.TILE, R.string.setup_tile_title, R.string.setup_tile_body, R.string.setup_tile_button);

    fun isReady(app: BrokerApp): Boolean = when (this) {
        NOTIFICATIONS -> notificationsOn(app)
        LOCK_SCREEN -> app.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
        BACKGROUND -> batteryFree(app)
        TILE -> app.prefs.setupTileAdded
    }
}

internal fun notificationsOn(app: BrokerApp) = app.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

internal fun batteryFree(app: BrokerApp, pkg: String = app.packageName) =
    app.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(pkg)

internal fun listIncompleteReadiness(app: BrokerApp): Set<SetupReadiness> =
    SetupReadiness.entries.filterNot { it.isReady(app) }.toSet()

internal fun setupStepsLeft(app: BrokerApp) = listIncompleteReadiness(app).count { !app.prefs.isStepSkipped(it.step) }

internal fun downloadShell(context: Context) {
    BrokerApp.of(context).installSource.connectionServicePage?.let { openUrl(context, it) }
}

@Composable
internal fun SetupPhone(app: BrokerApp, tick: Long, onUp: (() -> Unit)?, onNext: () -> Unit) {
    val resumed = rememberResumeCount()
    val incomplete = remember(tick, resumed) { listIncompleteReadiness(app) }
    val remaining = SetupFlow.toSkip(incomplete, SetupReadiness.entries.filter { app.prefs.isStepSkipped(it.step) }.toSet())

    SetupPage(
        stringResource(R.string.setup_phone_ready), SetupPart.THIS_PHONE, onUp,
        buttons = {
            if (remaining.isEmpty()) {
                FilledButton(stringResource(R.string.setup_continue), onNext, Modifier.fillMaxWidth())
            } else {
                OutlinedButton(stringResource(R.string.setup_skip_for_now), {
                    remaining.forEach { app.prefs.skipStep(it.step) }
                    onNext()
                }, Modifier.fillMaxWidth())
            }
        },
    ) {
        Gap(Dimens.labelGap)
        ReadinessRows(app, SetupReadiness.entries, incomplete)
    }
}

@Composable
internal fun ReadinessRows(app: BrokerApp, rows: List<SetupReadiness>, incomplete: Set<SetupReadiness>) {
    val context = LocalContext.current
    var error by rememberSaveable { mutableStateOf<Int?>(null) }
    val actions = rememberGrantActions(app)

    fun act(row: SetupReadiness) {
        when (row) {
            SetupReadiness.NOTIFICATIONS ->
                actions.requestNotifications()
            SetupReadiness.LOCK_SCREEN -> openIntentOrAppInfo(
                context,
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, toPackageUri(context.packageName)),
                notificationSettingsIntent(context),
            )
            SetupReadiness.BACKGROUND -> openBatteryDialog(context)
            SetupReadiness.TILE -> {
                error = null
                val statusBar = context.getSystemService(StatusBarManager::class.java)
                BrokerLog.catchAndRecordFailure("Quick Settings tile request failed") {
                    statusBar.requestAddTileService(
                        ComponentName(app, KillSwitchTile::class.java), context.getString(R.string.common_receptor),
                        AndroidIcon.createWithResource(app, R.drawable.ic_receptor), context.mainExecutor,
                    ) { result ->
                        if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                            result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
                        ) {
                            app.prefs.setupTileAdded = true
                            app.changed()
                        }
                    }
                }.onFailure { error = R.string.setup_tile_dialog_failed }
            }
        }
    }

    Group {
        rows.forEach { row ->
            item {
                SetupActionRow(stringResource(row.title), stringResource(row.subtitle), row !in incomplete,
                    action = stringResource(row.button), onAction = { act(row) })
            }
        }
    }
    error?.let { Para(stringResource(it), quiet = true, top = Dimens.labelGap) }
}

@Composable
internal fun SetupActionRow(title: String, subtitle: String, isDone: Boolean, action: String?, onAction: () -> Unit) {
    val trailing = if (isDone) Trailing.Tick else action?.let { Trailing.Pill(it, onClick = onAction) }
    ListRow(title, subtitle = subtitle, trailing = trailing)
}
