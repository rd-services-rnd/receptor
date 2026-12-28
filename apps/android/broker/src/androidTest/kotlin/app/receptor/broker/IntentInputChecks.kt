package app.receptor.broker

import android.content.Intent
import android.os.BatteryManager
import receptor.core.android.BatteryInput
import receptor.core.android.BootInput
import receptor.core.android.BrokerOpenInput
import receptor.core.android.BrokerServiceInput
import receptor.core.android.RequestIdInput

object IntentInputChecks {
    fun verify(): Int {
        var checked = 0
        for (action in listOf(null, "", "unknown", BrokerService.ACTION_PAUSE, BrokerService.ACTION_DELETE_TRIGGER,
            BrokerService.ACTION_KEEP_ACCESS, BrokerService.ACTION_STEP_DOWN)) {
            for (id in listOf(null, "", " trigger ")) {
                val intent = Intent(action).apply { if (id != null) putExtra("id", id) }
                val expected = when (action) {
                    BrokerService.ACTION_PAUSE -> "pause"
                    BrokerService.ACTION_DELETE_TRIGGER -> id?.let { "delete:$it" } ?: "start"
                    BrokerService.ACTION_KEEP_ACCESS -> id?.let { "keep:$it" } ?: "start"
                    BrokerService.ACTION_STEP_DOWN -> id?.let { "down:$it" } ?: "start"
                    else -> "start"
                }
                check(broker(intent) == expected) { "Service intent changed" }
                checked++
            }
        }
        check(broker(null) == "start")
        checked++
        for ((value, expected) in listOf(null to BrokerOpenInput.UNCHANGED, "" to BrokerOpenInput.UNCHANGED,
            MainActivity.OPEN_ACTIVITY to BrokerOpenInput.ACTIVITY, MainActivity.OPEN_CONNECTIONS to BrokerOpenInput.CONNECTIONS,
            MainActivity.OPEN_UPDATES to BrokerOpenInput.UPDATES, MainActivity.OPEN_ADDRESS to BrokerOpenInput.ADDRESS,
            MainActivity.OPEN_MODULES to BrokerOpenInput.MODULES, MainActivity.OPEN_HOME to BrokerOpenInput.HOME,
            "keep_on" to BrokerOpenInput.UNCHANGED)) {
            val intent = Intent().apply { if (value != null) putExtra(MainActivity.EXTRA_OPEN, value) }
            check(BrokerOpenInput.parse(intent.getStringExtra(MainActivity.EXTRA_OPEN)) == expected) { "Open extra changed" }
            checked++
        }
        for (id in listOf(null, "", " request ")) {
            val intent = Intent().apply { if (id != null) putExtra(ApprovalActivity.EXTRA_ID, id) }
            var reads = 0
            val actual = RequestIdInput.parse(intent.getStringExtra(ApprovalActivity.EXTRA_ID)).findId { reads++; "pending" }
            check(actual == (id ?: "pending") && reads == if (id == null) 1 else 0) { "Request extra changed" }
            checked++
        }
        check(BootInput.parse(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED) == BootInput.BOOT)
        check(BootInput.parse(Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED) == BootInput.REPLACED)
        check(battery(null) == "?%")
        check(battery(Intent()) == "?%")
        check(battery(Intent().putExtra(BatteryManager.EXTRA_LEVEL, 50).putExtra(BatteryManager.EXTRA_SCALE, 200)
            .putExtra(BatteryManager.EXTRA_PLUGGED, 2)) == "25% charging")
        return checked + 5
    }

    private fun battery(intent: Intent?): String = (intent?.let {
        BatteryInput.parse(it.getIntExtra(BatteryManager.EXTRA_LEVEL, BatteryInput.DEFAULT_LEVEL),
            it.getIntExtra(BatteryManager.EXTRA_SCALE, BatteryInput.DEFAULT_SCALE)) { it.getIntExtra(BatteryManager.EXTRA_PLUGGED, BatteryInput.DEFAULT_PLUGGED) }
    } ?: BatteryInput.Missing).description

    private fun broker(intent: Intent?): String = when (val input = BrokerServiceInput.parse(intent?.action) { intent?.getStringExtra(BrokerServiceInput.EXTRA_ID) }) {
        BrokerServiceInput.Pause -> "pause"
        is BrokerServiceInput.DeleteTrigger -> "delete:${input.id}"
        is BrokerServiceInput.KeepAccess -> "keep:${input.connectionId}"
        is BrokerServiceInput.StepDown -> "down:${input.connectionId}"
        BrokerServiceInput.Start -> "start"
    }
}
