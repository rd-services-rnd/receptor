package app.receptor.broker.ui.screens.module

import android.Manifest.permission
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import androidx.annotation.StringRes
import app.receptor.broker.BrokerLog
import app.receptor.broker.R
import app.receptor.broker.modules.DiscoveredPackage

internal enum class AndroidAccessLine(@StringRes val text: Int, vararg val permissions: String) {
    ACCESSIBILITY(R.string.modules_access_accessibility),
    READ_TEXTS(R.string.modules_access_read_texts, permission.READ_SMS, permission.RECEIVE_SMS),
    SEND_TEXTS(R.string.modules_access_send_texts, permission.SEND_SMS),
    BACKGROUND_LOCATION(R.string.modules_access_background_location, permission.ACCESS_BACKGROUND_LOCATION),
    LOCATION(R.string.modules_access_location, permission.ACCESS_FINE_LOCATION, permission.ACCESS_COARSE_LOCATION),
    ALL_FILES(R.string.modules_access_all_files, permission.MANAGE_EXTERNAL_STORAGE),
    MEDIA(
        R.string.modules_access_media,
        permission.READ_MEDIA_IMAGES, permission.READ_MEDIA_VIDEO, permission.READ_MEDIA_AUDIO, permission.READ_MEDIA_VISUAL_USER_SELECTED,
    ),
    NOTIFICATIONS(R.string.modules_access_notifications, permission.POST_NOTIFICATIONS),
    INTERNET(R.string.modules_access_internet, permission.INTERNET),
}

internal data class AndroidAccessSummary(val lines: List<AndroidAccessLine>, val others: List<String>)

internal fun summariseAndroidAccess(permissions: Collection<String>, hasInternet: Boolean, usesAccessibility: Boolean): AndroidAccessSummary {
    val requested = permissions.toSet()
    val lines = AndroidAccessLine.entries.filter { line ->
        when (line) {
            AndroidAccessLine.ACCESSIBILITY -> usesAccessibility
            AndroidAccessLine.INTERNET -> hasInternet
            AndroidAccessLine.LOCATION -> permission.ACCESS_BACKGROUND_LOCATION !in requested && line.permissions.any { it in requested }
            AndroidAccessLine.MEDIA -> permission.MANAGE_EXTERNAL_STORAGE !in requested && line.permissions.any { it in requested }
            else -> line.permissions.any { it in requested }
        }
    }
    val known = AndroidAccessLine.entries.flatMapTo(mutableSetOf()) { it.permissions.toList() }
    return AndroidAccessSummary(lines, (requested - known).sorted())
}

internal fun summariseAndroidAccess(pkg: DiscoveredPackage) =
    summariseAndroidAccess(pkg.requestedPermissions, pkg.hasInternet, pkg.usesAccessibility)

internal fun PackageManager.listOwnerGrantedLabels(permissions: List<String>): List<String> = permissions.mapNotNull { name ->
    BrokerLog.catchAndRecordFailure("Module permission label lookup failed") {
        getPermissionInfo(name, 0)
            .takeIf { isGrantedByOwner(it.protection, it.protectionFlags) }
            ?.loadLabel(this)?.toString()?.replaceFirstChar(Char::uppercase)
    }.getOrNull()
}.distinct()

internal fun isGrantedByOwner(protection: Int, protectionFlags: Int): Boolean = when (protection) {
    PermissionInfo.PROTECTION_DANGEROUS -> true
    PermissionInfo.PROTECTION_SIGNATURE -> protectionFlags and PermissionInfo.PROTECTION_FLAG_APPOP != 0
    else -> false
}
