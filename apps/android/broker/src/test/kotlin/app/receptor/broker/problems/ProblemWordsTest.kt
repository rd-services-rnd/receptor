package app.receptor.broker.problems

import app.receptor.broker.MainActivity
import app.receptor.broker.StringsXml
import app.receptor.broker.notify.UsageNotice
import app.receptor.broker.notify.UsagePause
import app.receptor.broker.notify.getDestination
import app.receptor.broker.ui.screens.home.HomeLinkHeader
import app.receptor.broker.ui.screens.home.NeedsYou
import app.receptor.broker.ui.screens.home.buildActivityChangedCard
import app.receptor.broker.ui.screens.home.buildHomeLinkHeader
import app.receptor.broker.ui.screens.home.buildModuleBlockedCard
import app.receptor.broker.ui.screens.home.buildNeedsAccessCard
import app.receptor.broker.ui.screens.home.buildRequestChannelCard
import app.receptor.broker.ui.screens.home.buildUsageLimitCard
import app.receptor.broker.ui.screens.home.buildStoppedCard
import app.receptor.uikit.page.BannerTone
import receptor.core.audit.LogAlteration
import receptor.core.auth.Connection
import receptor.core.connection.HomeLinkStatus
import receptor.core.doctor.ShellCondition
import receptor.core.problems.OwnerProblem
import receptor.core.problems.ProblemConcern
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProblemWordsTest {
    private fun text(id: Int, args: List<Any>): String = StringsXml.getText(id).format(*args.toTypedArray())

    private fun agent(name: String) = Connection(name.lowercase(), "rc_$name", name, "https://example.com/cb", "grant_$name", 1_000L, 1_000L, name = name)

    private val everything = ProblemFacts(
        isPhoneNotLinked = true,
        stopped = StoppedConnection(didStart = true),
        signedOut = listOf(agent("Claude")),
        needingAccess = listOf(NamedSubject("location", "Location")),
        blockedModules = listOf(NamedSubject("com.example.screen", "Receptor Screen")),
        alteration = LogAlteration(12),
        usagePause = UsagePause("requests-per-day", UsageNotice("Receptor address paused until 10:00", "Daily limit reached.")),
    )

    private fun words(concern: ProblemConcern, facts: ProblemFacts = everything) = ProblemWords.find(concern, facts, ::text)

    @Test fun `each problem has its own words`() {
        assertEquals(
            mapOf(
                ProblemConcern.PHONE_NOT_LINKED to ProblemWords("This phone isn't linked any more", "Agents can't reach it until you link it again."),
                ProblemConcern.CONNECTION_STOPPED to ProblemWords("Receptor's connection has stopped", "Agents can't reach this phone until you restart it."),
                ProblemConcern.AGENT_SIGNED_OUT to ProblemWords("Claude can't reach this phone", "Its sign-in didn't finish or has ended."),
                ProblemConcern.ANDROID_ACCESS_OFF to ProblemWords("Android access is off for Location", "Agents can't use it until you allow it."),
                ProblemConcern.MODULE_BLOCKED to ProblemWords("Receptor Screen is off", "It may be from a different developer. Review it to turn it on again."),
                ProblemConcern.ACTIVITY_CHANGED to ProblemWords("Activity was changed", "Some entries may be wrong or missing. If you didn't expect this, disconnect your agents."),
                ProblemConcern.USAGE_LIMIT to ProblemWords("Receptor address paused until 10:00", "Daily limit reached."),
            ),
            ProblemConcern.entries.associateWith { words(it) },
        )
    }

    @Test fun `several of the same problem share one notification`() {
        val facts = ProblemFacts(
            signedOut = listOf(agent("Claude"), agent("Codex")),
            needingAccess = listOf(NamedSubject("location", "Location"), NamedSubject("camera", "Camera")),
            blockedModules = listOf(NamedSubject("a", "Receptor Screen"), NamedSubject("b", "Receptor Texts")),
        )
        assertEquals(ProblemWords("Claude and Codex can't reach this phone", "Open Receptor to reconnect them."), words(ProblemConcern.AGENT_SIGNED_OUT, facts))
        assertEquals(ProblemWords("Android access is off for Location, Camera", "Agents can't use them until you allow them."), words(ProblemConcern.ANDROID_ACCESS_OFF, facts))
        assertEquals(
            ProblemWords("Receptor Screen and Receptor Texts are off", "They may be from different developers. Review them to turn them on again."),
            words(ProblemConcern.MODULE_BLOCKED, facts),
        )
    }

    @Test fun `a phone with nothing wrong has no problems and no words`() {
        assertTrue(ProblemFacts().toProblems().isEmpty())
        ProblemConcern.entries.forEach { assertNull(words(it, ProblemFacts())) }
    }

    @Test fun `every fact becomes a problem named by what it is about`() {
        assertEquals(
            setOf(
                OwnerProblem(ProblemConcern.PHONE_NOT_LINKED),
                OwnerProblem(ProblemConcern.CONNECTION_STOPPED),
                OwnerProblem(ProblemConcern.AGENT_SIGNED_OUT, "claude"),
                OwnerProblem(ProblemConcern.ANDROID_ACCESS_OFF, "location"),
                OwnerProblem(ProblemConcern.MODULE_BLOCKED, "com.example.screen"),
                OwnerProblem(ProblemConcern.ACTIVITY_CHANGED, "12"),
                OwnerProblem(ProblemConcern.USAGE_LIMIT, "requests-per-day"),
            ),
            everything.toProblems(),
        )
    }

    @Test fun `a connection that never started is told apart from one that stopped`() {
        fun title(didStart: Boolean) = ProblemWords.buildStopped(StoppedConnection(didStart), ::text).title
        assertEquals("Receptor's connection couldn't start", title(didStart = false))
        assertEquals("Receptor's connection has stopped", title(didStart = true))
    }

    @Test fun `only a failed start or a long silence counts as stopped`() {
        fun find(condition: ShellCondition) = findStoppedConnection(condition)
        assertEquals(StoppedConnection(didStart = false), find(ShellCondition.StartFailed("port in use")))
        assertEquals(StoppedConnection(didStart = true), find(ShellCondition.Silent(null)))
        listOf(ShellCondition.Paused, ShellCondition.Starting, ShellCondition.NotRunning(1), ShellCondition.Reporting(1)).forEach { assertNull(find(it)) }
    }

    @Test fun `the status names an outage only once it has been told and while it lasts`() {
        val unlinked = OwnerProblem(ProblemConcern.PHONE_NOT_LINKED)
        val signedOut = OwnerProblem(ProblemConcern.AGENT_SIGNED_OUT, "claude")
        assertNull(findOutage(current = setOf(unlinked), told = emptySet()))
        assertNull(findOutage(current = emptySet(), told = setOf(unlinked)))
        assertNull(findOutage(current = setOf(signedOut), told = setOf(signedOut)))
        assertEquals(ProblemConcern.PHONE_NOT_LINKED, findOutage(current = setOf(unlinked), told = setOf(unlinked)))
    }

    @Test fun `each card says what its notification says`() {
        fun NeedsYou.toWords() = ProblemWords(title, text)
        assertEquals(words(ProblemConcern.ANDROID_ACCESS_OFF), buildNeedsAccessCard("Location", {}, ::text).toWords())
        assertEquals(words(ProblemConcern.MODULE_BLOCKED), buildModuleBlockedCard("Receptor Screen", {}, ::text).toWords())
        assertEquals(words(ProblemConcern.ACTIVITY_CHANGED), buildActivityChangedCard({}, {}, ::text).toWords())
        assertEquals(words(ProblemConcern.USAGE_LIMIT), buildUsageLimitCard(everything.usagePause!!, {}, ::text).toWords())
        assertEquals(words(ProblemConcern.CONNECTION_STOPPED), buildStoppedCard(everything.stopped!!, ::text, emptyList()).toWords())
        val link = buildHomeLinkHeader(HomeLinkStatus.NotLinked, null) { id, _ -> StringsXml.getText(id) }!!
        assertEquals(words(ProblemConcern.PHONE_NOT_LINKED), ProblemWords(link.title, link.line))
    }

    @Test fun `an unlinked phone offers to link again and other link trouble doesn't`() {
        fun header(status: HomeLinkStatus): HomeLinkHeader? = buildHomeLinkHeader(status, null) { id, _ -> StringsXml.getText(id) }
        assertEquals(true, header(HomeLinkStatus.NotLinked)?.canLinkAgain)
        assertEquals(false, header(HomeLinkStatus.Down(null))?.canLinkAgain)
        assertEquals(false, header(HomeLinkStatus.Connecting)?.canLinkAgain)
    }

    @Test fun `cards that never clear by themselves can be dismissed`() {
        fun labels(card: NeedsYou) = card.actions.map { it.text }
        assertEquals(listOf("Open Activity", "Dismiss"), labels(buildActivityChangedCard({}, {}, ::text)))
        assertEquals(listOf("Dismiss"), labels(buildUsageLimitCard(everything.usagePause!!, {}, ::text)))
        assertEquals(listOf("Review"), labels(buildModuleBlockedCard("Receptor Screen", {}, ::text)))
    }

    @Test fun `blocked request notifications get their own card`() {
        val card = buildRequestChannelCard({}, ::text)
        assertEquals("Request notifications are off, so requests can't reach you.", card.title)
        assertEquals(BannerTone.Ask, card.tone)
        assertEquals(listOf("Turn on notifications"), card.actions.map { it.text })
    }

    @Test fun `a tap opens where the problem is fixed, or Home when its card has the button`() {
        assertEquals(
            mapOf(
                ProblemConcern.PHONE_NOT_LINKED to MainActivity.OPEN_ADDRESS,
                ProblemConcern.CONNECTION_STOPPED to MainActivity.OPEN_HOME,
                ProblemConcern.AGENT_SIGNED_OUT to MainActivity.OPEN_CONNECTIONS,
                ProblemConcern.ANDROID_ACCESS_OFF to MainActivity.OPEN_HOME,
                ProblemConcern.MODULE_BLOCKED to MainActivity.OPEN_MODULES,
                ProblemConcern.ACTIVITY_CHANGED to MainActivity.OPEN_ACTIVITY,
                ProblemConcern.USAGE_LIMIT to MainActivity.OPEN_HOME,
            ),
            ProblemConcern.entries.associateWith { it.getDestination() },
        )
    }
}
