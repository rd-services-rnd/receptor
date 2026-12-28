package app.receptor.broker

import app.receptor.broker.sandbox.SandboxRemovals
import kotlin.test.Test
import kotlin.test.assertEquals

class SandboxRemovalsTest {
    @Test fun `sandbox removal ends grants jobs and assignment and notifies changed`() {
        val events = mutableListOf<String>()
        SandboxRemovals.onRemoved(
            isUpdate = false,
            deleteGrants = { events += "grants" },
            endJobs = { events += "jobs" },
            removeAssignment = { events += "assignment" },
            recordEvent = { events += "event:$it" },
            onChanged = { events += "changed" },
        )
        assertEquals(
            listOf("grants", "jobs", "assignment", "event:Sandbox removed and its assignment ended", "changed"),
            events,
        )
    }

    @Test fun `sandbox update ends grants and jobs without dropping assignment and still notifies`() {
        val events = mutableListOf<String>()
        SandboxRemovals.onRemoved(
            isUpdate = true,
            deleteGrants = { events += "grants" },
            endJobs = { events += "jobs" },
            removeAssignment = { events += "assignment" },
            recordEvent = { events += "event:$it" },
            onChanged = { events += "changed" },
        )
        assertEquals(
            listOf("grants", "jobs", "event:Sandbox updated and its grants and jobs ended", "changed"),
            events,
        )
    }
}
