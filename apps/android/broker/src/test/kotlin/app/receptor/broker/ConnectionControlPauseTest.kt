package app.receptor.broker

import kotlin.test.Test
import kotlin.test.assertEquals

class ConnectionControlPauseTest {
    private val memberStart = Regex("\n    (?:private |internal )?(?:suspend )?fun ")
    private val pausedGuard = Regex("""^\w+\([^)]*\)(?:: Boolean)? \{\n +if \(app\.access\.isPaused\(\)\) return(?: false)?\n""")

    @Test fun `every start or request of the connection is refused while Receptor is paused`() {
        val members = BrokerSourceTree.get("ConnectionControl.kt").readText().split(memberStart)
        val starts = members.filter { "host.start()" in it || "host.report()" in it || "host.createLinkCode()" in it || "host.giveUpHosted(" in it }
        assertEquals(GUARDED_MEMBERS, starts.size)
        assertEquals(emptyList(), starts.filterNot { pausedGuard.containsMatchIn(it) }.map { it.substringBefore('(') })
    }

    private companion object {
        const val GUARDED_MEMBERS = 4
    }
}
