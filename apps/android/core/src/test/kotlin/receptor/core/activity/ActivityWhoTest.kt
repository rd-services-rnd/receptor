package receptor.core.activity

import receptor.core.audit.AuditActor
import receptor.core.auth.Connection
import kotlin.test.Test
import kotlin.test.assertEquals

class ActivityWhoTest {
    private fun connection(id: String, name: String) =
        Connection(id, "rc_$id", name, "https://example.com/cb", "grant_$id", 1_000L, 1_000L, name = name)

    @Test fun `active connections, owner, system and everyone map to their labels`() {
        val connections = listOf(connection("c1", "Claude"))
        assertEquals(ActivityWho.Label.Everyone, ActivityWho.findLabel(null, connections))
        assertEquals(ActivityWho.Label.Agent("Claude"), ActivityWho.findLabel("c1", connections))
        assertEquals(ActivityWho.Label.Owner, ActivityWho.findLabel(AuditActor.OWNER, connections))
        assertEquals(ActivityWho.Label.Receptor, ActivityWho.findLabel("system", connections))
    }

    @Test fun `a removed connection maps to RemovedAgent and stays selectable in the sheet`() {
        val connections = listOf(connection("c1", "Claude"))
        assertEquals(ActivityWho.Label.RemovedAgent, ActivityWho.findLabel("c2", connections))
        assertEquals(
            listOf(
                ActivityWho.Option(null, ActivityWho.Label.Everyone),
                ActivityWho.Option("c1", ActivityWho.Label.Agent("Claude")),
                ActivityWho.Option("c2", ActivityWho.Label.RemovedAgent),
                ActivityWho.Option(AuditActor.OWNER, ActivityWho.Label.Owner),
                ActivityWho.Option("system", ActivityWho.Label.Receptor),
            ),
            ActivityWho.buildOptions("c2", connections),
        )
    }

    @Test fun `an active or cleared selection adds no removed connection option`() {
        val connections = listOf(connection("c1", "Claude"))
        assertEquals(
            listOf(
                ActivityWho.Option(null, ActivityWho.Label.Everyone),
                ActivityWho.Option("c1", ActivityWho.Label.Agent("Claude")),
                ActivityWho.Option(AuditActor.OWNER, ActivityWho.Label.Owner),
                ActivityWho.Option("system", ActivityWho.Label.Receptor),
            ),
            ActivityWho.buildOptions("c1", connections),
        )
        assertEquals(ActivityWho.buildOptions("c1", connections), ActivityWho.buildOptions(null, connections))
    }
}
