package receptor.core.cli

import receptor.core.android.BrokerServiceInput
import receptor.core.android.BrokerOpenInput
import receptor.core.android.RequestIdInput
import receptor.core.android.BootInput
import kotlin.test.Test
import kotlin.test.assertEquals

class AndroidEntryInputTest {
    @Test fun brokerActionsOnlyReadAnIdForTriggerDeletion() {
        for (action in listOf(null, "", "unknown", "app.receptor.broker.PAUSE", "app.receptor.broker.DELETE_TRIGGER")) {
            for (id in listOf(null, "", " trigger ")) {
                var reads = 0
                val actual = broker(action) { reads++; id }
                val expected = when (action) {
                    "app.receptor.broker.PAUSE" -> "pause"
                    "app.receptor.broker.DELETE_TRIGGER" -> id?.let { "delete:$it" } ?: "start"
                    else -> "start"
                }
                assertEquals(expected, actual)
                assertEquals(if (action == "app.receptor.broker.DELETE_TRIGGER") 1 else 0, reads)
            }
        }
    }

    @Test fun checkInAnswersNameTheirAgentAndDoNothingWithoutOne() {
        for ((action, answer) in listOf("app.receptor.broker.KEEP_ACCESS" to "keep", "app.receptor.broker.STEP_DOWN" to "down")) {
            assertEquals("$answer:c1", broker(action) { "c1" })
            assertEquals("start", broker(action) { null })
        }
    }

    @Test fun navigationAndRequestIdsKeepEmptyAndUnknownExtras() {
        for ((value, expected) in listOf(null to "unchanged", "" to "unchanged", "unknown" to "unchanged", "keep_on" to "unchanged",
            "activity" to "activity", "connections" to "connections", "updates" to "updates", "address" to "address")) {
            assertEquals(expected, open(value))
        }
        for (value in listOf(null, "", " id ")) {
            var pendingReads = 0
            val selected = request(value) { pendingReads++; "pending" }
            assertEquals(value ?: "pending", selected)
            assertEquals(if (value == null) 1 else 0, pendingReads)
        }
    }

    @Test fun bootOnlyRecordsBootAndStartsAfterRecognisedActions() {
        for ((action, expected) in listOf(null to "ignore", "" to "ignore", "unknown" to "ignore",
            "android.intent.action.BOOT_COMPLETED" to "boot", "android.intent.action.MY_PACKAGE_REPLACED" to "replaced")) {
            assertEquals(expected, boot(action))
        }
    }

    private fun broker(action: String?, id: () -> String?): String = when (val input = BrokerServiceInput.parse(action, id)) {
        BrokerServiceInput.Start -> "start"
        BrokerServiceInput.Pause -> "pause"
        is BrokerServiceInput.DeleteTrigger -> "delete:${input.id}"
        is BrokerServiceInput.KeepAccess -> "keep:${input.connectionId}"
        is BrokerServiceInput.StepDown -> "down:${input.connectionId}"
    }

    private fun open(value: String?): String = when (BrokerOpenInput.parse(value)) {
        BrokerOpenInput.ACTIVITY -> "activity"
        BrokerOpenInput.CONNECTIONS -> "connections"
        BrokerOpenInput.UPDATES -> "updates"
        BrokerOpenInput.ADDRESS -> "address"
        BrokerOpenInput.MODULES -> "modules"
        BrokerOpenInput.HOME -> "home"
        BrokerOpenInput.FIRST_QUESTION -> "first_question"
        BrokerOpenInput.UNCHANGED -> "unchanged"
    }

    private fun request(value: String?, pending: () -> String?) = RequestIdInput.parse(value).findId(pending)

    private fun boot(action: String?): String = when (BootInput.parse(action, "android.intent.action.BOOT_COMPLETED", "android.intent.action.MY_PACKAGE_REPLACED")) {
        BootInput.BOOT -> "boot"
        BootInput.REPLACED -> "replaced"
        BootInput.IGNORE -> "ignore"
    }
}
