package app.receptor.androidkit

import android.Manifest
import android.app.ActivityManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Environment
import android.os.PowerManager
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.connection.ListenPort
import receptor.core.http.isLoopbackHost
import receptor.core.remote.ConnectionRef
import receptor.core.wire.ConnectionReport
import receptor.core.wire.HostedGiveUpReport
import receptor.core.wire.RuntimeHeartbeat
import receptor.core.wire.TrafficPath
import java.net.URI
import java.time.Instant

data class HeartbeatInput(
    val instance: String,
    val startedAtMs: Long,
    val running: Boolean,
    val addresses: List<String>,
    val takenPorts: Set<ListenPort>,
    val errorDetail: String?,
    val hasHostedLink: Boolean,
    val hostedBase: String?,
    val hostedRoutePrefix: String?,
    val hostedAccount: String?,
    val readyConnections: Set<ConnectionRef>,
    val hostedState: String?,
    val hostedError: String?,
    val giveUp: HostedGiveUpReport?,
    val tailnetIp: String?,
    val tailnetName: String?,
    val traffic: Map<TrafficPath, Long>,
)

object HeartbeatReport {
    fun read(context: Context, input: HeartbeatInput): JsonObject = with(context) {
        val packageInfo = packageManager.getPackageInfo(packageName, 0)
        buildJsonObject {
            put(RuntimeHeartbeat.INSTANCE_KEY, input.instance)
            put("version", packageInfo.versionName)
            put("up", ((System.currentTimeMillis() - input.startedAtMs) / MS_PER_MINUTE).toString() + "m")
            input.addresses.find { !isLoopbackHost(URI(it).host) }?.let { put(RuntimeHeartbeat.TAILNET_URL_KEY, it.removeSuffix("/mcp")) }
            if (input.hasHostedLink) {
                input.hostedBase?.let { put(RuntimeHeartbeat.HOSTED_URL_KEY, "$it/mcp") }
                input.hostedRoutePrefix?.let { put(RuntimeHeartbeat.HOSTED_ROUTE_KEY, it) }
                input.hostedAccount?.let { put(RuntimeHeartbeat.HOSTED_ACCOUNT_KEY, it) }
                if (input.readyConnections.isNotEmpty()) put(ConnectionReport.READY.key, ConnectionReport.READY.build(input.readyConnections))
                input.hostedState?.let { put(RuntimeHeartbeat.HOSTED_STATE_KEY, it) }
                input.hostedError?.let { put(RuntimeHeartbeat.HOSTED_ERROR_KEY, it) }
            }
            input.giveUp?.let { g ->
                put(HostedGiveUpReport.AT, g.atMs.toString())
                g.request?.let { put(HostedGiveUpReport.REQUEST, it) }
                put(HostedGiveUpReport.RESULT, g.result.key)
            }
            put(RuntimeHeartbeat.SERVER_KEY, if (input.running) input.addresses.joinToString(" ") else (input.errorDetail ?: "stopped"))
            put("standby_bucket", getSystemService(UsageStatsManager::class.java).appStandbyBucket)
            put(RuntimeHeartbeat.VERSION_CODE_KEY, packageInfo.longVersionCode)
            put(RuntimeHeartbeat.RUNNING_KEY, input.running)
            if (input.takenPorts.isNotEmpty()) put(RuntimeHeartbeat.TAKEN_PORTS_KEY, ListenPort.toWire(input.takenPorts))
            input.errorDetail?.let { put(RuntimeHeartbeat.ERROR_KEY, it) }
            input.tailnetIp?.let { ip ->
                put(RuntimeHeartbeat.TAILNET_IP_KEY, ip)
                input.tailnetName?.let { put(RuntimeHeartbeat.TAILNET_NAME_KEY, it) }
            }
            input.traffic.forEach { (path, at) -> put(path.heartbeatKey, at) }
            put("battery_unrestricted", getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName))
            put("media", listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO).all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED })
            put("audio", checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED)
            put("all_files", Environment.isExternalStorageManager())
            val exit = getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(packageName, 0, 1).firstOrNull()
            put("last_exit", exit?.let { "reason ${it.reason} at ${Instant.ofEpochMilli(it.timestamp)}" + (it.description?.let { d -> " ($d)" } ?: "") } ?: "none recorded")
        }
    }

    private const val MS_PER_MINUTE = 60_000L
}
