package app.receptor.broker.modules

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import app.receptor.broker.BrokerLog
import receptor.core.modules.AndroidPermissionName
import receptor.core.modules.ModuleDeclarationLimits
import receptor.core.modules.ModulePackageName
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.ModuleQuote
import receptor.core.sha256
import receptor.core.toHex

internal class AndroidModulePackages(context: Context) : ModulePackages {
    private val ownerPackage = context.packageName
    private val pm = context.packageManager

    override fun listModuleServices(): List<DiscoveredService>? =
        BrokerLog.catchAndRecordFailure("Module service query failed") {
            pm.queryIntentServices(Intent(ModuleProtocol.DISCOVERY_ACTION), SERVICE_FLAGS).mapNotNull { result ->
                val service = result.serviceInfo ?: return@mapNotNull null
                val packageName = service.packageName
                if (packageName == ownerPackage || !ModulePackageName.isValid(packageName)) return@mapNotNull null
                DiscoveredService(
                    packageName,
                    service.exported,
                    service.permission,
                    service.metaData?.getInt(ModuleProtocol.DECLARATION_METADATA)?.takeUnless { it == 0 },
                    service.name,
                )
            }
        }.getOrNull()

    override fun readDeclarationBytes(service: DiscoveredService, resourceId: Int): ByteArray? =
        BrokerLog.catchAndRecordFailure("Module declaration read failed") {
            val appInfo = pm.getApplicationInfo(service.packageName, APPLICATION_FLAGS)
            val resources = pm.getResourcesForApplication(appInfo)
            resources.openRawResource(resourceId).use { it.readNBytes(ModuleDeclarationLimits.MAX_BYTES + 1) }
        }.getOrNull()

    override fun findPackage(packageName: String): DiscoveredPackage? =
        BrokerLog.catchAndRecordFailure("Module package lookup failed") {
            val info = pm.getPackageInfo(packageName, PACKAGE_FLAGS)
            require(info.packageName == packageName && info.firstInstallTime > 0 && info.lastUpdateTime > 0)
            val signers = info.signingInfo?.apkContentsSigners.orEmpty()
                .mapTo(mutableSetOf()) { sha256(it.toByteArray()).toHex() }
            check(signers.isNotEmpty()) { "Module signing information unavailable" }
            val permissions = AndroidPermissionName.select(info.requestedPermissions.orEmpty().toList())
            if (permissions.skippedCount > 0) BrokerLog.recordFailure("Skipped ${permissions.skippedCount} module permission names")
            DiscoveredPackage(
                packageName,
                readLabel(info.applicationInfo, packageName),
                signers,
                permissions.valid,
                pm.checkPermission(Manifest.permission.INTERNET, packageName) == PackageManager.PERMISSION_GRANTED,
                info.firstInstallTime,
                info.lastUpdateTime,
                usesAccessibility = info.services.orEmpty().any { it.permission == Manifest.permission.BIND_ACCESSIBILITY_SERVICE },
                hasTooManyPermissions = permissions.isOverLimit,
            )
        }.getOrNull()

    private fun readLabel(info: ApplicationInfo?, packageName: String): String {
        if (info == null) return packageName
        return BrokerLog.catchAndRecordFailure("Module label lookup failed") {
            ModuleQuote.singleLine(pm.getApplicationLabel(info).toString(), MAX_LABEL_CODE_POINTS)
        }.getOrNull()?.takeIf(String::isNotBlank) ?: packageName
    }

    override fun hasSigningCertificate(packageName: String, sha256Digest: ByteArray): Boolean? =
        BrokerLog.catchAndRecordFailure("Module certificate check failed") {
            pm.hasSigningCertificate(packageName, sha256Digest, PackageManager.CERT_INPUT_SHA256)
        }.getOrNull()

    companion object {
        private const val MAX_LABEL_CODE_POINTS = 80
        private val SERVICE_FLAGS = PackageManager.ResolveInfoFlags.of(PackageManager.GET_META_DATA.toLong())
        private val APPLICATION_FLAGS = PackageManager.ApplicationInfoFlags.of(0)
        private val PACKAGE_FLAGS = PackageManager.PackageInfoFlags.of(
            (PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES).toLong(),
        )
    }
}
