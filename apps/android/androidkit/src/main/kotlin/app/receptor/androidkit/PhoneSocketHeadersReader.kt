package app.receptor.androidkit

import android.content.Context
import android.os.Build
import android.provider.Settings
import receptor.core.gateway.PhoneSocketHeaders

fun readPhoneSocketHeaders(context: Context): PhoneSocketHeaders {
    val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
    return PhoneSocketHeaders.of(version, readDeviceName(context))
}

fun readDeviceName(context: Context): String =
    Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) ?: Build.MODEL
