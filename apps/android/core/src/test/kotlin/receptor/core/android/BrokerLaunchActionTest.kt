package receptor.core.android

import kotlin.test.Test
import kotlin.test.assertEquals

class BrokerLaunchActionTest {
    private val enrolUri = "app.receptor.broker://enrol?enrolGrant=g&account=a%40b.example&signature=sig"

    @Test
    fun `fresh intents resolve enrol links and open extras`() {
        assertEquals(
            BrokerLaunchAction.GatewayAddress(enrolUri),
            BrokerLaunchAction.resolve(enrolUri, BrokerOpenInput.OPEN_ACTIVITY, null, null, isRecreated = false, isFromHistory = false),
        )
        assertEquals(
            BrokerLaunchAction.Open(BrokerOpenInput.ACTIVITY),
            BrokerLaunchAction.resolve(null, BrokerOpenInput.OPEN_ACTIVITY, null, null, isRecreated = false, isFromHistory = false),
        )
        assertEquals(
            BrokerLaunchAction.Open(BrokerOpenInput.CONNECTIONS),
            BrokerLaunchAction.resolve(null, BrokerOpenInput.OPEN_CONNECTIONS, null, null, isRecreated = false, isFromHistory = false),
        )
        assertEquals(
            BrokerLaunchAction.Open(BrokerOpenInput.UPDATES),
            BrokerLaunchAction.resolve(null, BrokerOpenInput.OPEN_UPDATES, null, null, isRecreated = false, isFromHistory = false),
        )
        assertEquals(
            BrokerLaunchAction.Open(BrokerOpenInput.ADDRESS),
            BrokerLaunchAction.resolve(null, BrokerOpenInput.OPEN_ADDRESS, null, null, isRecreated = false, isFromHistory = false),
        )
        assertEquals(
            BrokerLaunchAction.Open(BrokerOpenInput.MODULES),
            BrokerLaunchAction.resolve(null, BrokerOpenInput.OPEN_MODULES, null, null, isRecreated = false, isFromHistory = false),
        )
        assertEquals(
            BrokerLaunchAction.Open(BrokerOpenInput.HOME),
            BrokerLaunchAction.resolve(null, BrokerOpenInput.OPEN_HOME, null, null, isRecreated = false, isFromHistory = false),
        )
        assertEquals(
            BrokerLaunchAction.Open(BrokerOpenInput.FIRST_QUESTION),
            BrokerLaunchAction.resolve(null, BrokerOpenInput.OPEN_FIRST_QUESTION, null, null, isRecreated = false, isFromHistory = false),
        )
        assertEquals(
            BrokerLaunchAction.Unchanged,
            BrokerLaunchAction.resolve(null, "unknown", null, null, isRecreated = false, isFromHistory = false),
        )
    }

    @Test
    fun `an address with nothing after it only opens Receptor`() {
        assertEquals(
            BrokerLaunchAction.Unchanged,
            BrokerLaunchAction.resolve("app.receptor.broker://relay", null, null, null, isRecreated = false, isFromHistory = false),
        )
    }

    @Test
    fun `stepping an agent down needs a connection and a fresh launch`() {
        fun resolve(id: String?, isRecreated: Boolean = false, isFromHistory: Boolean = false) =
            BrokerLaunchAction.resolve(null, null, id, null, isRecreated, isFromHistory)
        assertEquals(BrokerLaunchAction.StepDown("c1"), resolve("c1"))
        assertEquals(BrokerLaunchAction.Unchanged, resolve(" "))
        assertEquals(BrokerLaunchAction.Unchanged, resolve("c1", isRecreated = true))
        assertEquals(BrokerLaunchAction.Unchanged, resolve("c1", isFromHistory = true))
    }

    @Test
    fun `reviewing a file request needs its id and a fresh launch`() {
        fun resolve(id: String?, isRecreated: Boolean = false, isFromHistory: Boolean = false) =
            BrokerLaunchAction.resolve(null, null, null, id, isRecreated, isFromHistory)
        assertEquals(BrokerLaunchAction.ReviewFileRequest("r1"), resolve("r1"))
        assertEquals(BrokerLaunchAction.Unchanged, resolve(" "))
        assertEquals(BrokerLaunchAction.Unchanged, resolve("r1", isRecreated = true))
        assertEquals(BrokerLaunchAction.Unchanged, resolve("r1", isFromHistory = true))
    }

    @Test
    fun `reviewing a permission request needs its id and a fresh launch`() {
        fun resolve(id: String?, isRecreated: Boolean = false, isFromHistory: Boolean = false) =
            BrokerLaunchAction.resolve(null, null, null, null, isRecreated, isFromHistory, permissionRequestExtra = id)
        assertEquals(BrokerLaunchAction.ReviewPermissionRequest("r1"), resolve("r1"))
        assertEquals(BrokerLaunchAction.Unchanged, resolve(" "))
        assertEquals(BrokerLaunchAction.Unchanged, resolve("r1", isRecreated = true))
        assertEquals(BrokerLaunchAction.Unchanged, resolve("r1", isFromHistory = true))
    }

    @Test
    fun `recreated or recents launches ignore both enrol links and open extras`() {
        for ((recreated, fromHistory) in listOf(true to false, false to true, true to true)) {
            assertEquals(
                BrokerLaunchAction.Unchanged,
                BrokerLaunchAction.resolve(enrolUri, null, null, null, recreated, fromHistory),
            )
            assertEquals(
                BrokerLaunchAction.Unchanged,
                BrokerLaunchAction.resolve(null, BrokerOpenInput.OPEN_ACTIVITY, null, null, recreated, fromHistory),
            )
            assertEquals(
                BrokerLaunchAction.Unchanged,
                BrokerLaunchAction.resolve(null, BrokerOpenInput.OPEN_CONNECTIONS, null, null, recreated, fromHistory),
            )
            assertEquals(
                BrokerLaunchAction.Unchanged,
                BrokerLaunchAction.resolve(null, BrokerOpenInput.OPEN_UPDATES, null, null, recreated, fromHistory),
            )
            assertEquals(
                BrokerLaunchAction.Unchanged,
                BrokerLaunchAction.resolve(null, BrokerOpenInput.OPEN_ADDRESS, null, null, recreated, fromHistory),
            )
        }
    }
}
