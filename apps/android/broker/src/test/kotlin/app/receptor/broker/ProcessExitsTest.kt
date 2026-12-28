package app.receptor.broker

import android.app.ApplicationExitInfo
import app.receptor.broker.connection.ProcessExit
import app.receptor.broker.connection.ProcessExits
import kotlin.test.Test
import kotlin.test.assertEquals

class ProcessExitsTest {
    private fun agentText(reason: Int, status: Int = 0) = ProcessExits.toAgentText(ProcessExits.Last(reason, status, 0L, null))

    private fun ownerText(reason: Int) = ProcessExit.find(reason)?.ownerText ?: R.string.settings_stop_other

    @Test fun `agents read the reason each exit has always been given`() {
        assertEquals("low memory", agentText(ApplicationExitInfo.REASON_LOW_MEMORY))
        assertEquals("crash", agentText(ApplicationExitInfo.REASON_CRASH))
        assertEquals("crash", agentText(ApplicationExitInfo.REASON_CRASH_NATIVE))
        assertEquals("not responding", agentText(ApplicationExitInfo.REASON_ANR))
        assertEquals("stopped by user", agentText(ApplicationExitInfo.REASON_USER_REQUESTED))
        assertEquals("force-stopped", agentText(ApplicationExitInfo.REASON_USER_STOPPED))
        assertEquals("excessive resource use", agentText(ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE))
        assertEquals("frozen", agentText(ApplicationExitInfo.REASON_FREEZER))
        assertEquals("permission changed", agentText(ApplicationExitInfo.REASON_PERMISSION_CHANGE))
        assertEquals("dependency died", agentText(ApplicationExitInfo.REASON_DEPENDENCY_DIED))
        assertEquals("signal 9", agentText(ApplicationExitInfo.REASON_SIGNALED, status = 9))
        assertEquals("exited", agentText(ApplicationExitInfo.REASON_EXIT_SELF))
        assertEquals("other", agentText(ApplicationExitInfo.REASON_OTHER))
    }

    @Test fun `an exit agents have no word for is named by its number`() {
        assertEquals("reason ${ApplicationExitInfo.REASON_PACKAGE_UPDATED}", agentText(ApplicationExitInfo.REASON_PACKAGE_UPDATED))
        assertEquals("reason ${ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE}", agentText(ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE))
        assertEquals("reason 9999", agentText(9999))
    }

    @Test fun `the owner reads the reason each exit has always been given`() {
        assertEquals(R.string.settings_stop_low_memory, ownerText(ApplicationExitInfo.REASON_LOW_MEMORY))
        assertEquals(R.string.settings_stop_crash, ownerText(ApplicationExitInfo.REASON_CRASH))
        assertEquals(R.string.settings_stop_crash, ownerText(ApplicationExitInfo.REASON_CRASH_NATIVE))
        assertEquals(R.string.settings_stop_anr, ownerText(ApplicationExitInfo.REASON_ANR))
        assertEquals(R.string.settings_stop_user, ownerText(ApplicationExitInfo.REASON_USER_REQUESTED))
        assertEquals(R.string.settings_stop_user, ownerText(ApplicationExitInfo.REASON_USER_STOPPED))
        assertEquals(R.string.settings_stop_update, ownerText(ApplicationExitInfo.REASON_PACKAGE_UPDATED))
        assertEquals(R.string.settings_stop_update, ownerText(ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE))
        assertEquals(R.string.settings_stop_permission, ownerText(ApplicationExitInfo.REASON_PERMISSION_CHANGE))
        assertEquals(R.string.settings_stop_battery, ownerText(ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE))
        assertEquals(R.string.settings_stop_freezer, ownerText(ApplicationExitInfo.REASON_FREEZER))
        assertEquals(R.string.settings_stop_dependency, ownerText(ApplicationExitInfo.REASON_DEPENDENCY_DIED))
        assertEquals(R.string.settings_stop_self, ownerText(ApplicationExitInfo.REASON_EXIT_SELF))
        assertEquals(R.string.settings_stop_other, ownerText(ApplicationExitInfo.REASON_SIGNALED))
        assertEquals(R.string.settings_stop_other, ownerText(ApplicationExitInfo.REASON_OTHER))
        assertEquals(R.string.settings_stop_other, ownerText(9999))
    }
}
