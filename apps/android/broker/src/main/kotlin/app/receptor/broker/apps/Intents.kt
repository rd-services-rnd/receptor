package app.receptor.broker.apps

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import app.receptor.broker.BrokerLog
import java.io.File

internal fun toOpenedFileUri(context: Context, file: File): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.opened", file)

fun openIntent(context: Context, intent: Intent, vararg fallbacks: Intent): Boolean =
    openIntent(intent, fallbacks.toList()) { launchFirst(context, it) }

fun openIntentOrAppInfo(context: Context, intent: Intent, vararg fallbacks: Intent): Boolean =
    openIntentOrAppInfo(intent, fallbacks.toList(), appInfoIntent(context)) { launchFirst(context, it) }

internal fun <T> openIntent(intent: T, fallbacks: List<T>, launch: (List<T>) -> Boolean): Boolean =
    launch(toLaunchOrder(intent, fallbacks, lastResort = null))

internal fun <T> openIntentOrAppInfo(intent: T, fallbacks: List<T>, appInfo: T, launch: (List<T>) -> Boolean): Boolean =
    launch(toLaunchOrder(intent, fallbacks, lastResort = appInfo))

internal fun <T> toLaunchOrder(intent: T, fallbacks: List<T>, lastResort: T?): List<T> =
    listOf(intent) + fallbacks + listOfNotNull(lastResort)

private fun launchFirst(context: Context, intents: List<Intent>): Boolean {
    for (i in intents) {
        try {
            if (context !is Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i)
            return true
        } catch (_: ActivityNotFoundException) {
            BrokerLog.recordEvent("Intent launch unavailable")
        } catch (_: SecurityException) {
            BrokerLog.recordEvent("Intent launch unavailable")
        }
    }
    return false
}

fun toPackageUri(pkg: String): Uri = Uri.parse("package:$pkg")

fun appInfoIntent(context: Context, pkg: String = context.packageName) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, toPackageUri(pkg))
