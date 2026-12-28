package app.receptor.broker.events

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import receptor.core.events.EventKind
import android.Manifest
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.android.SystemBroadcastInput
import receptor.core.android.CallStateInput
import java.util.concurrent.Executors

class SystemEvents(private val app: BrokerApp) {
    private val executor = Executors.newSingleThreadExecutor()
    private var receiver: BroadcastReceiver? = null
    private var network: ConnectivityManager.NetworkCallback? = null
    private var call: TelephonyCallback? = null

    private fun isGranted(p: String) = app.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun start() {
        stop()
        val e = app.events
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val input = SystemBroadcastInput.parse(intent.action)
                if (input !is SystemBroadcastInput.Event) return
                when (input.kind.source) {
                    SystemBroadcastInput.Source.SYSTEM -> e.record(input.kind.event)
                    SystemBroadcastInput.Source.BLUETOOTH -> {
                        val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        val name = try { device?.name } catch (ex: SecurityException) {
                            BrokerLog.recordEvent("Could not read Bluetooth device name")
                            null
                        }
                        e.record(input.kind.event,
                            null, buildJsonObject { put("device", name ?: device?.address ?: "unknown") })
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            for (source in SystemBroadcastInput.Source.entries) {
                val enabled = when (source) {
                    SystemBroadcastInput.Source.SYSTEM -> true
                    SystemBroadcastInput.Source.BLUETOOTH -> isGranted(Manifest.permission.BLUETOOTH_CONNECT)
                }
                if (enabled) SystemBroadcastInput.Kind.entries.filter { it.source == source }.forEach { addAction(it.action) }
            }
        }
        app.registerReceiver(r, filter, Context.RECEIVER_EXPORTED)
        receiver = r

        val cm = app.getSystemService(ConnectivityManager::class.java)
        val nc = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) = Unit
            override fun onAvailable(n: Network) {
                val caps = cm.getNetworkCapabilities(n)
                val kind = when {
                    caps == null -> "unknown"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
                    else -> "other"
                }
                e.record(EventKind.NETWORK_CONNECTED, null, buildJsonObject { put("via", kind) })
            }
            override fun onLost(n: Network) { e.record(EventKind.NETWORK_LOST) }
        }
        cm.registerDefaultNetworkCallback(nc)
        network = nc

        if (isGranted(Manifest.permission.READ_PHONE_STATE)) {
            val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int) {
                    e.record(EventKind.CALL_STATE, null, buildJsonObject {
                        put("state", CallStateInput.parse(state, TelephonyManager.CALL_STATE_RINGING, TelephonyManager.CALL_STATE_OFFHOOK).label)
                    })
                }
            }
            app.getSystemService(TelephonyManager::class.java).registerTelephonyCallback(executor, cb)
            call = cb
        }
    }

    fun stop() {
        receiver?.let { BrokerLog.runOrLetRecorderHandleFailure("Could not unregister system receiver") { app.unregisterReceiver(it) } }
        receiver = null
        network?.let { BrokerLog.runOrLetRecorderHandleFailure("Could not unregister network callback") { app.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
        network = null
        call?.let { BrokerLog.runOrLetRecorderHandleFailure("Could not unregister call callback") { app.getSystemService(TelephonyManager::class.java).unregisterTelephonyCallback(it) } }
        call = null
    }
}
