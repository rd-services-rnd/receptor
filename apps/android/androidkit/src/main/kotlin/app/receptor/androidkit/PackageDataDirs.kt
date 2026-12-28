package app.receptor.androidkit

import android.content.Context
import android.content.pm.PackageManager
import receptor.core.files.AppDataDirs

class PackageDataDirs internal constructor(
    private val lookupDataDir: (String) -> String?,
) : AppDataDirs {
    constructor(context: Context) : this({ packageName ->
        findOrNullWhenNotInstalled(context, packageName)
    })

    override fun find(packageName: String): String? = lookupDataDir(packageName)

    private companion object {
        fun findOrNullWhenNotInstalled(context: Context, packageName: String): String? = try {
            context.packageManager.getApplicationInfo(packageName, 0).dataDir
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }
}
