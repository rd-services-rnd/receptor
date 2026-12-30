package app.receptor.broker.ui

import app.receptor.broker.notify.BrokerNotifications
import app.receptor.broker.apps.appInfoIntent
import app.receptor.broker.apps.openIntent
import app.receptor.broker.apps.openIntentOrAppInfo
import app.receptor.broker.apps.toPackageUri
import receptor.core.FailureRecorder
import receptor.core.android.DefaultBrowser
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import app.receptor.broker.BrokerLog
import app.receptor.broker.phone.readInstalledOrRecordFailure
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import app.receptor.broker.BrokerApp
import app.receptor.uikit.page.AppIcon as KitAppIcon
import app.receptor.uikit.theme.Dimens

@Composable
fun AppIcon(pkg: String, size: Dp = Dimens.icon) = KitAppIcon(pkg, BrokerLog::recordFailure, size)

tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

fun BrokerApp.ownerDid(action: AuditAction, detail: String, outcome: String = "ok") {
    audit.record(AuditActor.OWNER, action, detail, outcome)
    changed()
}

internal fun openIntentWithoutAppInfo(context: Context, intent: Intent) = openIntent(context, intent)

fun openAppInfo(context: Context, pkg: String = context.packageName) = openIntentOrAppInfo(context, appInfoIntent(context, pkg))

fun notificationSettingsIntent(context: Context): Intent =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

fun openRequestChannelSettings(context: Context) = openIntentOrAppInfo(
    context,
    Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .putExtra(Settings.EXTRA_CHANNEL_ID, BrokerNotifications.REQUESTS),
)

fun openNotificationSettings(context: Context) = openIntentOrAppInfo(context, notificationSettingsIntent(context))

fun openBatteryDialog(context: Context, pkg: String = context.packageName) = openIntentOrAppInfo(
    context,
    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, toPackageUri(pkg)),
    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
)

fun openUrl(context: Context, url: String) = openIntent(context, toPage(url))

fun openInBrowser(context: Context, url: String) = openIntent(context, toBrowserPage(context, url), toPage(url))

fun openBrowser(context: Context) = openIntent(context, browserIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

private fun toPage(url: String): Intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))

internal fun toBrowserPage(context: Context, url: String): Intent = toPage(url).apply {
    val browser = findDefaultBrowser(context)
    if (browser == null) selector = anyBrowser().selector else setPackage(browser)
}

internal fun browserIntent(context: Context): Intent =
    findDefaultBrowser(context)?.let(context.packageManager::getLaunchIntentForPackage) ?: anyBrowser()

private fun anyBrowser(): Intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER)

private fun findDefaultBrowser(context: Context): String? {
    val anyPage = Intent(Intent.ACTION_VIEW, Uri.fromParts(DefaultBrowser.ANY_PAGE_SCHEME, "", null)).addCategory(Intent.CATEGORY_BROWSABLE)
    return DefaultBrowser.find(context.packageManager.resolveActivity(anyPage, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName)
}

fun copy(context: Context, label: String, text: String, isSensitive: Boolean = false) {
    val clip = ClipData.newPlainText(label, text)
    if (isSensitive) clip.description.extras = android.os.PersistableBundle().apply {
        putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
    }
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}

fun share(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    openIntent(context, Intent.createChooser(send, null))
}

fun isInstalled(context: Context, pkg: String): Boolean = isInstalled(
    readPackage = { context.packageManager.getPackageInfo(pkg, 0) },
    isNotFound = { it is PackageManager.NameNotFoundException },
    recordFailure = BrokerLog::recordFailure,
    recordExpectedFailure = BrokerLog::recordEvent,
    isExpectedFailure = BrokerLog::isExpectedFailure,
)

internal fun isInstalled(
    readPackage: () -> Any?,
    isNotFound: (Throwable) -> Boolean,
    recordFailure: FailureRecorder,
    recordExpectedFailure: FailureRecorder = recordFailure,
    isExpectedFailure: (Throwable) -> Boolean = { false },
): Boolean = readInstalledOrRecordFailure(
    failureMessage = "Installed package lookup failed",
    isNotFound = isNotFound,
    recordFailure = recordFailure,
    recordExpectedFailure = recordExpectedFailure,
    isExpectedFailure = isExpectedFailure,
    read = readPackage,
) != null
