package app.receptor.broker

import app.receptor.broker.agents.AccessCheckIns
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.notify.buildAccessCheckInText
import app.receptor.broker.ui.date
import app.receptor.broker.ui.screens.home.findWideAccessLine
import receptor.core.auth.Connection
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.ModeChoice
import receptor.core.policy.RiskyAbilityId
import receptor.core.notifications.WideAccess
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AccessCheckInsTest {
    private val stored = mutableMapOf<String, WideAccess>()
    private val shown = mutableListOf<Pair<String, WideAccess>>()
    private val cleared = mutableListOf<String>()
    private val paused = mutableSetOf<String>()
    private var agents = listOf(agent("a", "Claude", AgentMode.FULL_ACCESS))
    private var canShow = true
    private var now = 0L

    private val checkIns = AccessCheckIns(
        listAgents = { agents },
        isPaused = { it in paused },
        findWideAccess = { stored[it] },
        saveIfUnchanged = { id, before, after -> (stored[id] == before).also { if (it) stored[id] = after } },
        canShow = { canShow },
        show = { agent, access -> shown += agent.connection.id to access },
        clear = { cleared += it },
        clock = { now },
    )

    private fun agent(id: String, name: String, mode: AgentMode) =
        OwnerPermissions.Agent(Connection(id, "client", name, "https://example.com/", "grant", 0, 0), AgentRecord.build(mode))

    private fun showDueAt(day: Int) {
        now = day * DAY_MS
        checkIns.showDue()
    }

    private fun text(id: Int, args: List<Any>): String = StringsXml.getText(id).format(*args.toTypedArray())

    @Test fun `an ignored check-in comes back once a month and changes no access`() {
        stored["a"] = WideAccess.buildStarted(0)
        for (day in 0..75) showDueAt(day)
        assertEquals(3, shown.size)
        assertEquals(listOf(0L, 0L, 0L), shown.map { it.second.sinceMs })
        assertEquals(74 * DAY_MS + WideAccess.CHECK_IN_INTERVAL_MS, stored.getValue("a").checkInAtMs)
    }

    @Test fun `keep puts the check-in away for a month from the answer`() {
        stored["a"] = WideAccess.buildStarted(0)
        showDueAt(14)
        now = 20 * DAY_MS
        checkIns.keep("a")
        assertEquals(listOf("a"), cleared)
        showDueAt(49)
        assertEquals(1, shown.size)
        showDueAt(50)
        assertEquals(2, shown.size)
    }

    @Test fun `an agent that asks is never checked on`() {
        agents = listOf(AgentMode.ASK_ME_FIRST, AgentMode.READ_ONLY, AgentMode.CAREFUL, AgentMode.TRUSTED).map { agent(it.key, it.label, it) }
        showDueAt(0)
        showDueAt(100)
        assertEquals(emptyList(), shown)
        assertEquals(emptyMap(), stored)
    }

    @Test fun `a Custom agent is checked on by what it can do, not by its mode`() {
        val asOpenAsAutopilot = AgentRecord(ModeChoice.Custom, AgentMode.CAREFUL.settings.copy(asking = emptySet(), asksAfterReading = false))
        val connection = agents.single().connection
        stored["a"] = WideAccess.buildStarted(0)
        agents = listOf(OwnerPermissions.Agent(connection, asOpenAsAutopilot))
        showDueAt(14)
        assertEquals(listOf("a"), shown.map { it.first })
        val narrower = listOf(asOpenAsAutopilot.settings.copy(canAct = false), asOpenAsAutopilot.settings.copy(asksEveryStep = true), AgentMode.CAREFUL.settings.copy(riskyAbilities = RiskyAbilityId.entries.toSet()))
        narrower.forEach { settings ->
            agents = listOf(OwnerPermissions.Agent(connection, AgentRecord(ModeChoice.Custom, settings)))
            showDueAt(100)
        }
        assertEquals(1, shown.size)
    }

    @Test fun `each agent has its own check-in`() {
        agents += agent("b", "Codex", AgentMode.AUTOPILOT)
        stored["a"] = WideAccess.buildStarted(0)
        stored["b"] = WideAccess.buildStarted(5 * DAY_MS)
        showDueAt(14)
        assertEquals(listOf("a"), shown.map { it.first })
        showDueAt(19)
        assertEquals(listOf("a", "b"), shown.map { it.first })
    }

    @Test fun `a check-in waits while the agent is paused or notifications are off`() {
        stored["a"] = WideAccess.buildStarted(0)
        paused += "a"
        showDueAt(14)
        paused.clear()
        canShow = false
        showDueAt(15)
        assertEquals(emptyList(), shown)
        canShow = true
        showDueAt(16)
        assertEquals(1, shown.size)
    }

    @Test fun `an agent with no recorded start gets two weeks and a check-in with no date`() {
        showDueAt(3)
        assertEquals(emptyList(), shown)
        showDueAt(17)
        assertNull(shown.single().second.sinceMs)
    }

    @Test fun `the notification gives the start date only when it is known`() {
        assertEquals("On since 11 Dec. It can act without asking you.", buildAccessCheckInText("11 Dec", ::text))
        assertEquals("It can act without asking you.", buildAccessCheckInText(null, ::text))
    }

    @Test fun `Home names the agent that has had wide access longest`() {
        agents = listOf(agent("a", "Claude", AgentMode.FULL_ACCESS), agent("b", "Codex", AgentMode.AUTOPILOT), agent("c", "Gemini", AgentMode.CAREFUL))
        stored["a"] = WideAccess.buildStarted(9 * DAY_MS)
        stored["b"] = WideAccess.buildStarted(4 * DAY_MS)
        stored["c"] = WideAccess.buildStarted(0)
        assertEquals("Codex has had Autopilot since ${date(4 * DAY_MS)}", findWideAccessLine(agents, stored::get, ::text))
        stored["a"] = WideAccess.buildWithUnknownStart(0)
        stored.remove("b")
        assertNull(findWideAccessLine(agents, stored::get, ::text))
    }

    private companion object {
        const val DAY_MS = 86_400_000L
    }
}
